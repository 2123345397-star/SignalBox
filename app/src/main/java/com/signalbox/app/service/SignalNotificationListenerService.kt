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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * 超低功耗纯本地状态栏通知实时监听服务：
 * 1. 先按包名与系统标志位 O(1) 丢弃无关/常驻/汇总通知，避免无谓读取 extras 与反序列化 Parcelable；
 * 2. 先做轻量文本哈希防抖（每 5s 最多裁剪一次缓存），再按需运行正则解析与 Room 落库；
 * 3. 维护 isConnected 状态避免宿主页面每次 ON_RESUME 都触发系统 Binder 重绑。
 */
class SignalNotificationListenerService : NotificationListenerService() {

    private val signalTextParser = SignalTextParser()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cacheLock = Any()
    private val recentNotificationCache = LinkedHashMap<String, Long>(MAX_CACHE_ENTRIES + 1, 0.75f, true)
    private var lastPruneElapsedMs: Long = 0L

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
    }

    override fun onListenerDisconnected() {
        isConnected = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.isOngoing) return
        val packageName = sbn.packageName ?: return
        if (!NotificationTextExtractor.isSupportedPackage(packageName)) return

        val notification = sbn.notification ?: return
        val skipFlags = Notification.FLAG_GROUP_SUMMARY or
            Notification.FLAG_FOREGROUND_SERVICE or
            Notification.FLAG_NO_CLEAR
        if ((notification.flags and skipFlags) != 0) return

        val extras = notification.extras ?: return
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        // 严格按 EXTRA_BIG_TEXT -> EXTRA_MESSAGES -> EXTRA_TEXT 优先级，有 bigText 时跳过 Parcelable 解包以省电
        val messages = if (bigText.isNullOrBlank()) extractMessagingStyleLines(extras) else emptyList()
        val normalText = if (bigText.isNullOrBlank() && messages.isEmpty()) {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        } else {
            null
        }
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()

        val probeBody = bigText?.takeIf { it.isNotBlank() }
            ?: messages.joinToString("\n").takeIf { it.isNotBlank() }
            ?: normalText.orEmpty()
        if (NotificationTextExtractor.isPlaceholderOnly(probeBody) && !title.contains("@")) {
            return
        }
        if (!NotificationTextExtractor.mightContainSignalKeyword(title, probeBody)) {
            return
        }

        // 仅对命中候选关键词的通知做滑窗防抖，避免日常闲聊污染缓存与争用锁
        val rawDebounceKey = "$packageName|${title.hashCode()}|${probeBody.hashCode()}"
        val nowElapsedMs = SystemClock.elapsedRealtime()
        if (isDuplicateWithinWindow(rawDebounceKey, nowElapsedMs)) {
            return
        }

        serviceScope.launch {
            try {
                val payload = NotificationPayload(
                    packageName = packageName,
                    title = title,
                    extraBigText = bigText,
                    extraMessages = messages,
                    extraText = normalText,
                    receivedAt = LocalDateTime.now()
                )
                val signalItem = signalTextParser.parseNotification(payload) ?: return@launch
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
        isConnected = false
        serviceScope.cancel()
        synchronized(cacheLock) {
            recentNotificationCache.clear()
        }
        super.onDestroy()
    }

    private fun isDuplicateWithinWindow(key: String, nowElapsedMs: Long): Boolean {
        synchronized(cacheLock) {
            if (nowElapsedMs - lastPruneElapsedMs >= PRUNE_INTERVAL_MS) {
                lastPruneElapsedMs = nowElapsedMs
                val iterator = recentNotificationCache.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (nowElapsedMs - entry.value > DEBOUNCE_WINDOW_MS) {
                        iterator.remove()
                    }
                }
            }

            val lastSeen = recentNotificationCache[key]
            if (lastSeen != null && nowElapsedMs - lastSeen <= DEBOUNCE_WINDOW_MS) {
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
        private const val DEBOUNCE_WINDOW_MS = 90_000L
        private const val PRUNE_INTERVAL_MS = 5_000L
        private const val MAX_CACHE_ENTRIES = 128

        @Volatile
        var isConnected: Boolean = false
            private set
    }
}
