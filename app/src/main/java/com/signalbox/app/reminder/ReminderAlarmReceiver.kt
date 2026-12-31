package com.signalbox.app.reminder

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.signalbox.app.MainActivity
import com.signalbox.app.SignalBoxApp
import com.signalbox.app.data.local.ReminderDeliveryMode
import com.signalbox.app.service.NotificationAlertHelper
import com.signalbox.app.ui.reminder.StrongReminderActivity
import com.signalbox.domain.model.ReminderIntensity
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 接收本地截止闹钟触发广播与通知栏「标记已完成」快捷操作。
 */
class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != ReminderScheduler.ACTION_TRIGGER_REMINDER &&
            action != ReminderScheduler.ACTION_MARK_COMPLETED_FROM_NOTIFICATION
        ) {
            return
        }

        val signalId = intent.getStringExtra(ReminderScheduler.EXTRA_SIGNAL_ID)
            ?.takeIf { it.isNotBlank() }
            ?: return

        val appContext = context.applicationContext
        val app = appContext as? SignalBoxApp ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ReminderScheduler.ACTION_MARK_COMPLETED_FROM_NOTIFICATION -> {
                        handleMarkCompleted(appContext, app, signalId, intent)
                    }

                    ReminderScheduler.ACTION_TRIGGER_REMINDER -> {
                        handleTriggerReminder(appContext, app, signalId, intent)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed handling reminder broadcast action=$action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleMarkCompleted(
        appContext: Context,
        app: SignalBoxApp,
        signalId: String,
        intent: Intent
    ) {
        val notifyId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, -1)
        if (notifyId > 0) {
            runCatching { NotificationManagerCompat.from(appContext).cancel(notifyId) }
        }
        ReminderScheduler.cancelNotificationsForSignal(appContext, signalId)
        ReminderScheduler.cancelSnoozeAlarm(appContext, signalId)

        app.repository.markCompletedIfPending(signalId)
        app.rescheduleRemindersNow(force = false)
    }

    private suspend fun handleTriggerReminder(
        appContext: Context,
        app: SignalBoxApp,
        signalId: String,
        intent: Intent
    ) {
        val item = app.repository.getSignalById(signalId)
        if (item != null && item.status == SignalStatus.PENDING) {
            val now = LocalDateTime.now()
            val intensity = intent.getStringExtra(ReminderScheduler.EXTRA_INTENSITY)
                ?.let { raw -> runCatching { ReminderIntensity.valueOf(raw) }.getOrNull() }
                ?: UrgencyAndConflictCalculator.resolveReminderIntensity(now, item.deadline)

            val reasonLabel = intent.getStringExtra(ReminderScheduler.EXTRA_REASON_LABEL)
                ?.takeIf { it.isNotBlank() }
                ?: if (intensity == ReminderIntensity.STRONG_ALARM) {
                    "临近截止强提醒"
                } else {
                    "待办阶段提醒"
                }

            ReminderScheduler.ensureReminderChannels(appContext)
            val reminderPrefs = app.reminderPreferencesStore.settingsState.value
            if (NotificationAlertHelper.canPostNotifications(appContext)) {
                when (intensity) {
                    ReminderIntensity.GENTLE -> {
                        if (reminderPrefs.vibrateEnabled) {
                            ReminderScheduler.vibrateOnce(appContext, 150L)
                        }
                        postGentleNotification(
                            context = appContext,
                            item = item,
                            reasonLabel = reasonLabel,
                            usePopupChannel = !reminderPrefs.gentleSoundEnabled
                        )
                    }
                    ReminderIntensity.STRONG_ALARM -> {
                        when (reminderPrefs.deliveryMode) {
                            ReminderDeliveryMode.POPUP_ONLY -> {
                                if (reminderPrefs.vibrateEnabled) {
                                    ReminderScheduler.vibrateOnce(appContext, 220L)
                                }
                                postStrongPopupNotification(appContext, item, reasonLabel)
                            }
                            ReminderDeliveryMode.RING_ONLY -> {
                                if (reminderPrefs.vibrateEnabled) {
                                    ReminderScheduler.vibrateOnce(appContext, 220L)
                                }
                                postStrongAlarmNotification(
                                    context = appContext,
                                    item = item,
                                    reasonLabel = reasonLabel,
                                    showFullScreenPopup = false
                                )
                            }
                            ReminderDeliveryMode.RING_AND_POPUP -> {
                                if (reminderPrefs.vibrateEnabled && !ReminderScheduler.canUseFullScreenIntent(appContext)) {
                                    ReminderScheduler.vibrateOnce(appContext, 220L)
                                }
                                postStrongAlarmNotification(
                                    context = appContext,
                                    item = item,
                                    reasonLabel = reasonLabel,
                                    showFullScreenPopup = true
                                )
                            }
                        }
                    }
                }
            }
        }
        app.rescheduleRemindersNow(force = false)
    }

    @SuppressLint("MissingPermission")
    private fun postGentleNotification(
        context: Context,
        item: SignalItem,
        reasonLabel: String,
        usePopupChannel: Boolean = false
    ) {
        val notifyId = ReminderScheduler.notificationIdFor(item.id, ReminderIntensity.GENTLE)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifyId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val completePendingIntent = buildCompleteActionPendingIntent(context, item.id, notifyId)

        val subjectPrefix = item.courseOrGroup.ifBlank { item.type.displayName }
        val deadlinePart = item.deadline?.format(deadlineFormatter)
            ?: item.deadlineText?.takeIf { it.isNotBlank() }
            ?: "待确认截止时间"
        val shortText = "$reasonLabel · 截止 $deadlinePart"
        val bigText = buildString {
            append(shortText)
            item.submissionInfo.method?.takeIf { it.isNotBlank() }?.let {
                append("\n提交方式：")
                append(it)
            }
            item.submissionInfo.namingTemplate?.takeIf { it.isNotBlank() }?.let {
                append("\n命名格式：")
                append(it)
            }
        }

        val channelId = if (usePopupChannel) {
            ReminderScheduler.CHANNEL_STRONG_POPUP
        } else {
            ReminderScheduler.CHANNEL_GENTLE_REMINDERS
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("待办提醒 · $subjectPrefix：${item.title}")
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "标记已完成", completePendingIntent)
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(notifyId, notification) }
    }

    @SuppressLint("MissingPermission")
    private fun postStrongPopupNotification(
        context: Context,
        item: SignalItem,
        reasonLabel: String
    ) {
        val notifyId = ReminderScheduler.notificationIdFor(item.id, ReminderIntensity.STRONG_ALARM)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifyId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val completePendingIntent = buildCompleteActionPendingIntent(context, item.id, notifyId)
        val deadlinePart = item.deadline?.format(deadlineFormatter)
            ?: item.deadlineText?.takeIf { it.isNotBlank() }
            ?: "请尽快确认"
        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_STRONG_POPUP)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("DDL 紧急提醒 · ${item.title}")
            .setContentText("$reasonLabel · 截止 $deadlinePart")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "已提交完成", completePendingIntent)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notifyId, notification) }
    }

    @SuppressLint("MissingPermission")
    private fun postStrongAlarmNotification(
        context: Context,
        item: SignalItem,
        reasonLabel: String,
        showFullScreenPopup: Boolean = true
    ) {
        val notifyId = ReminderScheduler.notificationIdFor(item.id, ReminderIntensity.STRONG_ALARM)
        val fullScreenIntent = StrongReminderActivity.createIntent(
            context = context,
            signalId = item.id,
            reasonLabel = reasonLabel,
            notificationId = notifyId
        )
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            notifyId,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val completePendingIntent = buildCompleteActionPendingIntent(context, item.id, notifyId)

        val deadlinePart = item.deadline?.format(deadlineFormatter)
            ?: item.deadlineText?.takeIf { it.isNotBlank() }
            ?: "请尽快确认"
        val shortText = if (showFullScreenPopup) {
            "$reasonLabel · 截止 $deadlinePart，点此进入强提醒页"
        } else {
            "$reasonLabel · 截止 $deadlinePart（仅响铃提醒）"
        }
        val bigText = buildString {
            if (item.courseOrGroup.isNotBlank()) {
                append("课程/群：")
                append(item.courseOrGroup)
                append("\n")
            }
            append(shortText)
            item.submissionInfo.method?.takeIf { it.isNotBlank() }?.let {
                append("\n提交方式：")
                append(it)
            }
            item.submissionInfo.namingTemplate?.takeIf { it.isNotBlank() }?.let {
                append("\n命名格式：")
                append(it)
            }
        }

        val builder = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_STRONG_ALARMS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (showFullScreenPopup) "紧急强提醒 · ${item.title}" else "闹铃提醒 · ${item.title}")
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(fullScreenPendingIntent)
            .addAction(0, "已提交完成", completePendingIntent)
        if (showFullScreenPopup) {
            builder.setFullScreenIntent(fullScreenPendingIntent, true)
        }
        val notification = builder.build().apply {
            if (showFullScreenPopup && !ReminderScheduler.canUseFullScreenIntent(context)) {
                flags = flags or Notification.FLAG_INSISTENT
            }
        }

        runCatching { NotificationManagerCompat.from(context).notify(notifyId, notification) }
    }

    private fun buildCompleteActionPendingIntent(
        context: Context,
        signalId: String,
        notifyId: Int
    ): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderScheduler.ACTION_MARK_COMPLETED_FROM_NOTIFICATION
            putExtra(ReminderScheduler.EXTRA_SIGNAL_ID, signalId)
            putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifyId)
        }
        return PendingIntent.getBroadcast(
            context,
            notifyId + COMPLETE_ACTION_OFFSET,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val TAG = "ReminderAlarmReceiver"
        private const val COMPLETE_ACTION_OFFSET = 50_000
        private val deadlineFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    }
}
