package com.signalbox.app.service

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.signalbox.domain.model.NotificationPayload
import com.signalbox.domain.parser.NotificationTextExtractor
import java.time.LocalDateTime

/**
 * 纯本地状态栏通知监听器骨架：
 * 按 EXTRA_BIG_TEXT -> EXTRA_MESSAGES -> EXTRA_TEXT 优先级读取正文，
 * 交给 core-domain 过滤关键词与检测疑似截断。
 */
class SignalNotificationListenerService : NotificationListenerService() {

    private val extractor = NotificationTextExtractor()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val packageName = sbn?.packageName ?: return
        if (!NotificationTextExtractor.isSupportedPackage(packageName)) return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val messages = extractMessagingStyleLines(extras)

        val payload = NotificationPayload(
            packageName = packageName,
            title = title,
            extraBigText = bigText,
            extraMessages = messages,
            extraText = normalText,
            receivedAt = LocalDateTime.now()
        )

        val extraction = extractor.extract(payload)
        if (!extraction.isRelevantSignal) return

        // Phase 3 将在此接入本地 Room 入库、三级去重与截断轻提醒通知
    }

    private fun extractMessagingStyleLines(extras: android.os.Bundle): List<String> {
        val rawMessages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Bundle::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        } ?: return emptyList()

        return rawMessages.mapNotNull { item ->
            (item as? android.os.Bundle)?.getCharSequence("text")?.toString()?.takeIf { it.isNotBlank() }
        }
    }
}
