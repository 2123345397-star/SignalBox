package com.signalbox.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.signalbox.app.MainActivity
import com.signalbox.domain.model.SignalItem
import java.util.concurrent.atomic.AtomicBoolean

data class NotificationLaunchAction(
    val action: String,
    val courseHint: String = "",
    val sourceName: String = "",
    val token: Long = System.nanoTime()
)

object NotificationAlertHelper {

    const val CHANNEL_CAPTURE_ALERTS = "signalbox_capture_alerts"

    const val EXTRA_OPEN_ACTION = "extra_open_action"
    const val ACTION_FIX_TRUNCATION = "action_fix_truncation"
    const val ACTION_OPEN_SUSPECTED_UPDATES = "action_open_suspected_updates"
    const val EXTRA_FIX_COURSE_HINT = "extra_fix_course_hint"
    const val EXTRA_FIX_SOURCE_NAME = "extra_fix_source_name"

    private const val TRUNCATION_NOTIFY_BASE_ID = 21_000
    private const val SUSPECTED_UPDATE_NOTIFY_ID = 26_001
    private val channelsEnsured = AtomicBoolean(false)

    fun ensureChannels(context: Context) {
        if (channelsEnsured.get()) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_CAPTURE_ALERTS,
            "抓取与截断提醒",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "捕获到疑似截断或存在时间/要求变更的群通知时，发送本地轻提醒"
        }
        if (runCatching { manager.createNotificationChannel(channel) }.isSuccess) {
            channelsEnsured.set(true)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun notifyTruncatedSignal(context: Context, item: SignalItem) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val notifyId = TRUNCATION_NOTIFY_BASE_ID +
            ((item.fingerprint.ifBlank { item.id }.hashCode()) and 0x0FFF)
        val sourceLabel = item.primarySource.displayName
        val subject = item.courseOrGroup.ifBlank { item.title }.take(24)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_FIX_TRUNCATION
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ACTION, ACTION_FIX_TRUNCATION)
            putExtra(EXTRA_FIX_COURSE_HINT, item.courseOrGroup)
            putExtra(EXTRA_FIX_SOURCE_NAME, sourceLabel)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifyId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val shortText = "「$subject」通知可能被折叠，点此复制群原文一键补全"
        val detailText = buildString {
            append(shortText)
            item.truncationHint?.takeIf { it.isNotBlank() }?.let {
                append("\n")
                append(it)
            }
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_CAPTURE_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("疑似截断通知 · $sourceLabel")
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detailText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifyId, notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun notifySuspectedUpdate(
        context: Context,
        item: SignalItem,
        updateCount: Int
    ) {
        if (updateCount <= 0 || !canPostNotifications(context)) return
        ensureChannels(context)

        val sourceLabel = item.primarySource.displayName
        val subject = item.courseOrGroup.ifBlank { item.title }.take(24)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_SUSPECTED_UPDATES
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ACTION, ACTION_OPEN_SUSPECTED_UPDATES)
            putExtra(EXTRA_FIX_COURSE_HINT, item.courseOrGroup)
            putExtra(EXTRA_FIX_SOURCE_NAME, sourceLabel)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            SUSPECTED_UPDATE_NOTIFY_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (updateCount == 1) {
            "「$subject」截止时间或提交要求可能有变，点击核对是否覆盖原卡片"
        } else {
            "「$subject」等 $updateCount 条待办可能有变更，点击核对"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_CAPTURE_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("检测到疑似通知更新 · $sourceLabel")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(SUSPECTED_UPDATE_NOTIFY_ID, notification)
        }
    }
}
