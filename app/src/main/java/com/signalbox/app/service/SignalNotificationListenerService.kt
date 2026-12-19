package com.signalbox.app.service

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.signalbox.app.SignalBoxApp
import com.signalbox.domain.model.NotificationPayload
import com.signalbox.domain.parser.NotificationTextExtractor
import com.signalbox.domain.parser.SignalTextParser
import com.signalbox.domain.parser.TextNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * 纯本地状态栏通知实时监听服务：
 * 按 EXTRA_BIG_TEXT -> EXTRA_MESSAGES -> EXTRA_TEXT 优先级读取正文，
 * 经 core-domain 解析后执行 60 秒滑窗防抖、Room 三级去重落库与截断/疑似更新本地轻提醒。
 */
class SignalNotificationListenerService : NotificationListenerService() {

    private val signalTextParser = SignalTextParser()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cacheLock = Any()
    private val recentNotificationCache = LinkedHashMap<String, Long>(MAX_CACHE_ENTRIES + 1, 0.75f, true)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.isOngoing) return
        val packageName = sbn.packageName ?: return
        if (packageName == applicationContext.packageName) return
        if (!NotificationTextExtractor.isSupportedPackage(packageName)) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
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

        val signalItem = signalTextParser.parseNotification(payload) ?: return
        val debounceKey = buildDebounceKey(
            packageName = packageName,
            rawTitle = title,
            fallbackNormalizedTitle = signalItem.normalizedTitle,
            effectiveText = signalItem.rawContent
        )
        if (isDuplicateWithinWindow(debounceKey, SystemClock.elapsedRealtime())) {
            return
        }

        serviceScope.launch {
            try {
                val app = application as? SignalBoxApp ?: return@launch
                val summary = app.repository.importSignals(listOf(signalItem))
                if (signalItem.isTruncatedSuspected) {
                    NotificationAlertHelper.notifyTruncatedSignal(
                        context = applicationContext,
                        item = signalItem
                    )
                }
                if (summary.suspectedUpdateCount > 0) {
                    NotificationAlertHelper.notifySuspectedUpdate(
                        context = applicationContext,
                        item = signalItem,
                        updateCount = summary.suspectedUpdateCount
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist captured notification", e)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        synchronized(cacheLock) {
            recentNotificationCache.clear()
        }
        super.onDestroy()
    }

    private fun buildDebounceKey(
        packageName: String,
        rawTitle: String,
        fallbackNormalizedTitle: String,
        effectiveText: String
    ): String {
        val normalizedTitle = TextNormalizer.normalizeTitle(rawTitle).ifBlank { fallbackNormalizedTitle }
        return "$packageName|$normalizedTitle|$effectiveText"
    }

    private fun isDuplicateWithinWindow(key: String, nowElapsedMs: Long): Boolean {
        synchronized(cacheLock) {
            val iterator = recentNotificationCache.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (nowElapsedMs - entry.value > DEBOUNCE_WINDOW_MS) {
                    iterator.remove()
                }
            }

            if (recentNotificationCache.containsKey(key)) {
                recentNotificationCache[key] = nowElapsedMs
                return true
            }

            while (recentNotificationCache.size >= MAX_CACHE_ENTRIES) {
                val oldest = recentNotificationCache.entries.iterator()
                if (oldest.hasNext()) {
                    oldest.next()
                    oldest.remove()
                } else {
                    break
                }
            }
            recentNotificationCache[key] = nowElapsedMs
            return false
        }
    }

    private fun extractMessagingStyleLines(extras: Bundle): List<String> {
        val rawMessages = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }
        }.getOrNull() ?: return emptyList()

        return rawMessages.mapNotNull { item ->
            (item as? Bundle)?.getCharSequence("text")?.toString()?.takeIf { it.isNotBlank() }
        }
    }

    companion object {
        private const val TAG = "SignalNotificationSvc"
        private const val DEBOUNCE_WINDOW_MS = 60_000L
        private const val MAX_CACHE_ENTRIES = 128
    }
}
