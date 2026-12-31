package com.signalbox.app.reminder

import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.signalbox.app.MainActivity
import com.signalbox.app.data.local.ReminderPreferences
import com.signalbox.app.service.NotificationAlertHelper
import com.signalbox.app.util.NotificationPermissionHelper
import com.signalbox.domain.model.ReminderIntensity
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 本地 AlarmManager 逐层递增提醒调度器：
 * 维护温和提醒与强提醒闹铃双通知渠道，控制总闹钟上限并在无精准闹钟权限时优雅降级。
 */
object ReminderScheduler {

    const val CHANNEL_GENTLE_REMINDERS = "signalbox_gentle_reminders_v2"
    const val CHANNEL_STRONG_ALARMS = "signalbox_strong_alarms_v2"
    const val CHANNEL_STRONG_POPUP = "signalbox_strong_popup"
    private const val LEGACY_CHANNEL_GENTLE_REMINDERS = "signalbox_gentle_reminders"
    private const val LEGACY_CHANNEL_STRONG_ALARMS = "signalbox_strong_alarms"

    const val ACTION_TRIGGER_REMINDER = "com.signalbox.app.action.TRIGGER_REMINDER"
    const val ACTION_MARK_COMPLETED_FROM_NOTIFICATION =
        "com.signalbox.app.action.MARK_COMPLETED_FROM_NOTIFICATION"

    const val EXTRA_SIGNAL_ID = "extra_signal_id"
    const val EXTRA_INTENSITY = "extra_intensity"
    const val EXTRA_REASON_LABEL = "extra_reason_label"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    const val EXTRA_TRIGGER_EPOCH_MILLIS = "extra_trigger_epoch_millis"

    private const val PREFS_NAME = "signalbox_scheduled_alarms"
    private const val KEY_REGISTERED_REQUEST_CODES = "registered_request_codes"
    private const val KEY_SNOOZE_ENTRIES = "snooze_entries"
    private const val KEY_CHANNELS_V2_READY = "channels_v2_ready"
    private const val KEY_LAST_SCHEDULE_SIGNATURE = "last_schedule_signature"

    private const val MAX_SCHEDULED_ALARMS = 32
    private const val GENTLE_ALARM_WINDOW_MS = 15L * 60_000L
    private const val ALARM_REQUEST_BASE = 40_000
    private const val SNOOZE_REQUEST_BASE = 60_000
    private const val GENTLE_NOTIFICATION_BASE = 31_000
    private const val STRONG_NOTIFICATION_BASE = 36_000

    private val scheduleLock = Any()
    private val channelsEnsured = AtomicBoolean(false)

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        return runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
    }

    fun openExactAlarmSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.fromParts("package", context.packageName, null)
            ).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            val opened = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (opened) return true
        }
        return NotificationPermissionHelper.openAppDetailsSettings(context)
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching { manager.canUseFullScreenIntent() }.getOrDefault(false)
    }

    fun openFullScreenIntentSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.fromParts("package", context.packageName, null)
            ).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            val opened = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (opened) return true
        }
        return NotificationPermissionHelper.openAppDetailsSettings(context)
    }

    fun ensureReminderChannels(context: Context) {
        if (channelsEnsured.get()) return
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_CHANNELS_V2_READY, false)) {
            channelsEnsured.set(true)
            return
        }
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return

        // 清理旧版硬编码强制震动的通知渠道，确保设置页的「提醒时震动」开关真实生效
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_GENTLE_REMINDERS) }
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_STRONG_ALARMS) }

        val gentleChannel = NotificationChannel(
            CHANNEL_GENTLE_REMINDERS,
            "温和待办提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "距截止较充裕时的温和提醒弹窗，点击进入信标箱查看或一键打卡"
            enableVibration(false)
        }

        val strongChannel = NotificationChannel(
            CHANNEL_STRONG_ALARMS,
            "紧急强提醒闹铃",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "临近截止 6 小时内或强提醒节点的闹铃与全屏大字告警"
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (alarmUri != null) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setSound(alarmUri, attrs)
            }
        }

        val strongPopupChannel = NotificationChannel(
            CHANNEL_STRONG_POPUP,
            "QQ式弹窗提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "高优先级顶部横幅弹窗提醒，震动由应用设置统一控制"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val gentleOk = runCatching { manager.createNotificationChannel(gentleChannel) }.isSuccess
        val strongOk = runCatching { manager.createNotificationChannel(strongChannel) }.isSuccess
        val popupOk = runCatching { manager.createNotificationChannel(strongPopupChannel) }.isSuccess
        if (gentleOk && strongOk && popupOk) {
            prefs.edit().putBoolean(KEY_CHANNELS_V2_READY, true).apply()
            channelsEnsured.set(true)
        }
    }

    fun vibrateOnce(context: Context, durationMs: Long = 180L) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun sendTestPopupReminder(context: Context, prefs: ReminderPreferences): Boolean {
        if (!NotificationAlertHelper.canPostNotifications(context)) {
            return false
        }
        ensureReminderChannels(context)
        if (prefs.vibrateEnabled) {
            vibrateOnce(context, 180L)
        }
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            99_001,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val modeLabel = prefs.deliveryMode.label
        val notification = NotificationCompat.Builder(context, CHANNEL_STRONG_POPUP)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("信标箱 · 测试弹窗提醒")
            .setContentText("当前模式：$modeLabel${if (prefs.vibrateEnabled) "（已震动一下）" else "（静音无震动）"}")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(99_001, notification)
            true
        }.getOrDefault(false)
    }

    fun notificationIdFor(signalId: String, intensity: ReminderIntensity): Int {
        val hashSlot = signalId.hashCode() and 0x0FFF
        return when (intensity) {
            ReminderIntensity.GENTLE -> GENTLE_NOTIFICATION_BASE + hashSlot
            ReminderIntensity.STRONG_ALARM -> STRONG_NOTIFICATION_BASE + hashSlot
        }
    }

    fun cancelNotificationsForSignal(context: Context, signalId: String) {
        val manager = NotificationManagerCompat.from(context.applicationContext)
        runCatching { manager.cancel(notificationIdFor(signalId, ReminderIntensity.GENTLE)) }
        runCatching { manager.cancel(notificationIdFor(signalId, ReminderIntensity.STRONG_ALARM)) }
    }

    fun rescheduleAll(
        context: Context,
        items: List<SignalItem>,
        now: LocalDateTime = LocalDateTime.now(),
        force: Boolean = false
    ) {
        synchronized(scheduleLock) {
            val appContext = context.applicationContext
            val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

            val zoneId = ZoneId.systemDefault()
            val nowMillis = System.currentTimeMillis()
            val canExact = canScheduleExactAlarms(appContext)
            val bootCount = runCatching {
                Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
            }.getOrDefault(-1)

            val activePendingIds = items
                .asSequence()
                .filter { it.status == SignalStatus.PENDING }
                .map { it.id }
                .toSet()

            val storedSnoozes = HashSet(prefs.getStringSet(KEY_SNOOZE_ENTRIES, emptySet()).orEmpty())
            val snoozesToCancel = ArrayList<Int>()
            val snoozesToSchedule = ArrayList<SnoozeEntry>()
            val retainedSnoozes = HashSet<String>()
            for (entry in storedSnoozes) {
                val parsed = parseSnoozeEntry(entry) ?: continue
                if (parsed.signalId !in activePendingIds) {
                    snoozesToCancel.add(parsed.requestCode)
                    continue
                }
                val triggerMillis = parsed.triggerMillis
                if (triggerMillis != null) {
                    if (triggerMillis <= nowMillis) {
                        snoozesToCancel.add(parsed.requestCode)
                    } else {
                        snoozesToSchedule.add(parsed)
                        retainedSnoozes.add("${parsed.requestCode}|${parsed.signalId}|$triggerMillis")
                    }
                } else {
                    // 向后兼容旧版 2 段格式（requestCode|signalId）
                    retainedSnoozes.add(entry)
                }
            }

            val plannedAlarms = items
                .asSequence()
                .flatMap { UrgencyAndConflictCalculator.buildEscalatingReminderPlan(it, now).asSequence() }
                .sortedBy { it.triggerAt }
                .take(MAX_SCHEDULED_ALARMS)
                .mapNotNull { reminder ->
                    val triggerMillis = reminder.triggerAt.atZone(zoneId).toInstant().toEpochMilli()
                    if (triggerMillis <= nowMillis) null else (reminder to triggerMillis)
                }
                .toList()

            val scheduleSignature = buildString {
                append("b=").append(bootCount)
                append("|e=").append(canExact)
                append("|s=")
                retainedSnoozes.sorted().forEach { append(it).append(';') }
                append("|a=")
                plannedAlarms.forEachIndexed { index, (reminder, triggerMillis) ->
                    append(ALARM_REQUEST_BASE + index)
                    append(':').append(reminder.signalId)
                    append(':').append(reminder.intensity.name)
                    append(':').append(reminder.hoursBeforeDeadline == null)
                    append(':').append(reminder.reasonLabel)
                    append(':').append(triggerMillis)
                    append(';')
                }
            }

            if (!force &&
                snoozesToCancel.isEmpty() &&
                scheduleSignature == prefs.getString(KEY_LAST_SCHEDULE_SIGNATURE, null)
            ) {
                return
            }

            val oldCodes = HashSet(prefs.getStringSet(KEY_REGISTERED_REQUEST_CODES, emptySet()).orEmpty())
            for (rawCode in oldCodes) {
                val requestCode = rawCode.toIntOrNull() ?: continue
                cancelAlarmByRequestCode(appContext, alarmManager, requestCode)
            }
            for (requestCode in snoozesToCancel) {
                cancelAlarmByRequestCode(appContext, alarmManager, requestCode)
            }

            for (snooze in snoozesToSchedule) {
                val triggerMillis = snooze.triggerMillis ?: continue
                val pendingIntent = buildTriggerPendingIntent(
                    context = appContext,
                    requestCode = snooze.requestCode,
                    signalId = snooze.signalId,
                    intensity = ReminderIntensity.STRONG_ALARM,
                    reasonLabel = "小睡后再强提醒",
                    triggerMillis = triggerMillis
                )
                scheduleAlarmSafely(
                    alarmManager = alarmManager,
                    triggerAtMillis = triggerMillis,
                    pendingIntent = pendingIntent,
                    canExact = canExact,
                    intensity = ReminderIntensity.STRONG_ALARM
                )
            }

            val newCodes = HashSet<String>(plannedAlarms.size)
            plannedAlarms.forEachIndexed { index, (reminder, triggerMillis) ->
                val requestCode = ALARM_REQUEST_BASE + index
                val pendingIntent = buildTriggerPendingIntent(
                    context = appContext,
                    requestCode = requestCode,
                    signalId = reminder.signalId,
                    intensity = reminder.intensity,
                    reasonLabel = reminder.reasonLabel,
                    triggerMillis = triggerMillis
                )
                scheduleAlarmSafely(
                    alarmManager = alarmManager,
                    triggerAtMillis = triggerMillis,
                    pendingIntent = pendingIntent,
                    canExact = canExact,
                    intensity = reminder.intensity,
                    isCustomClockPoint = reminder.hoursBeforeDeadline == null
                )
                newCodes.add(requestCode.toString())
            }

            prefs.edit()
                .putStringSet(KEY_REGISTERED_REQUEST_CODES, newCodes)
                .putStringSet(KEY_SNOOZE_ENTRIES, retainedSnoozes)
                .putString(KEY_LAST_SCHEDULE_SIGNATURE, scheduleSignature)
                .apply()
        }
    }

    fun scheduleSnoozeAlarm(
        context: Context,
        signalId: String,
        snoozeMinutes: Int = 15
    ) {
        synchronized(scheduleLock) {
            val appContext = context.applicationContext
            val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
            val safeMinutes = snoozeMinutes.coerceAtLeast(1)
            val triggerMillis = System.currentTimeMillis() + safeMinutes * 60_000L
            val requestCode = snoozeRequestCodeFor(signalId)

            val pendingIntent = buildTriggerPendingIntent(
                context = appContext,
                requestCode = requestCode,
                signalId = signalId,
                intensity = ReminderIntensity.STRONG_ALARM,
                reasonLabel = "小睡 ${safeMinutes} 分钟后再强提醒",
                triggerMillis = triggerMillis
            )
            scheduleAlarmSafely(
                alarmManager = alarmManager,
                triggerAtMillis = triggerMillis,
                pendingIntent = pendingIntent,
                canExact = canScheduleExactAlarms(appContext),
                intensity = ReminderIntensity.STRONG_ALARM
            )

            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val entries = HashSet(prefs.getStringSet(KEY_SNOOZE_ENTRIES, emptySet()).orEmpty())
            entries.removeAll { existing ->
                val parsed = parseSnoozeEntry(existing)
                parsed != null && (parsed.signalId == signalId || parsed.requestCode == requestCode)
            }
            entries.add("$requestCode|$signalId|$triggerMillis")
            prefs.edit()
                .putStringSet(KEY_SNOOZE_ENTRIES, entries)
                .remove(KEY_LAST_SCHEDULE_SIGNATURE)
                .apply()
        }
    }

    fun cancelSnoozeAlarm(context: Context, signalId: String) {
        synchronized(scheduleLock) {
            val appContext = context.applicationContext
            val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
            val requestCode = snoozeRequestCodeFor(signalId)
            cancelAlarmByRequestCode(appContext, alarmManager, requestCode)

            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val entries = HashSet(prefs.getStringSet(KEY_SNOOZE_ENTRIES, emptySet()).orEmpty())
            val removed = entries.removeAll { existing ->
                val parsed = parseSnoozeEntry(existing)
                parsed != null && (parsed.signalId == signalId || parsed.requestCode == requestCode)
            }
            if (removed) {
                prefs.edit()
                    .putStringSet(KEY_SNOOZE_ENTRIES, entries)
                    .remove(KEY_LAST_SCHEDULE_SIGNATURE)
                    .apply()
            }
        }
    }

    private data class SnoozeEntry(
        val requestCode: Int,
        val signalId: String,
        val triggerMillis: Long?
    )

    private fun parseSnoozeEntry(entry: String): SnoozeEntry? {
        val firstSep = entry.indexOf('|')
        if (firstSep <= 0) return null
        val requestCode = entry.substring(0, firstSep).toIntOrNull() ?: return null
        val rest = entry.substring(firstSep + 1)
        if (rest.isBlank()) return null
        val lastSep = rest.lastIndexOf('|')
        if (lastSep > 0) {
            val triggerMillis = rest.substring(lastSep + 1).toLongOrNull()
            val signalId = rest.substring(0, lastSep)
            if (triggerMillis != null && signalId.isNotBlank()) {
                return SnoozeEntry(requestCode, signalId, triggerMillis)
            }
        }
        return SnoozeEntry(requestCode, rest, null)
    }

    private fun snoozeRequestCodeFor(signalId: String): Int {
        return SNOOZE_REQUEST_BASE + (signalId.hashCode() and 0x0FFF)
    }

    private fun buildTriggerPendingIntent(
        context: Context,
        requestCode: Int,
        signalId: String,
        intensity: ReminderIntensity,
        reasonLabel: String,
        triggerMillis: Long
    ): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_REMINDER
            putExtra(EXTRA_SIGNAL_ID, signalId)
            putExtra(EXTRA_INTENSITY, intensity.name)
            putExtra(EXTRA_REASON_LABEL, reasonLabel)
            putExtra(EXTRA_TRIGGER_EPOCH_MILLIS, triggerMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelAlarmByRequestCode(
        context: Context,
        alarmManager: AlarmManager,
        requestCode: Int
    ) {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_REMINDER
        }
        val existing = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (existing != null) {
            runCatching { alarmManager.cancel(existing) }
            runCatching { existing.cancel() }
        }
    }

    private fun scheduleAlarmSafely(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent,
        canExact: Boolean,
        intensity: ReminderIntensity,
        isCustomClockPoint: Boolean = false
    ) {
        if (intensity == ReminderIntensity.GENTLE && !isCustomClockPoint) {
            val windowed = runCatching {
                alarmManager.setWindow(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    GENTLE_ALARM_WINDOW_MS,
                    pendingIntent
                )
                true
            }.getOrDefault(false)
            if (windowed) return
        }

        val scheduledExact = if (canExact && intensity == ReminderIntensity.STRONG_ALARM) {
            runCatching {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                true
            }.getOrDefault(false)
        } else {
            false
        }
        if (!scheduledExact) {
            runCatching {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        }
    }
}
