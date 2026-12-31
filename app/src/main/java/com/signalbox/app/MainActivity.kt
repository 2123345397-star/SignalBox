package com.signalbox.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import com.signalbox.app.data.xuexitong.XuexitongSyncWorker
import com.signalbox.app.service.NotificationAlertHelper
import com.signalbox.app.service.NotificationLaunchAction
import com.signalbox.app.ui.SignalBoxViewModel
import com.signalbox.app.ui.screen.SignalBoxHomeScreen
import com.signalbox.app.ui.theme.SignalBoxTheme
import java.util.Locale

sealed interface SharedImportPayload {
    data class Text(val content: String) : SharedImportPayload
    data class Image(val uri: Uri) : SharedImportPayload
}

class MainActivity : ComponentActivity() {

    private var commandsOpen by mutableStateOf(false)
    private var pendingNotificationAction by mutableStateOf<NotificationLaunchAction?>(null)
    private var pendingSharedImport by mutableStateOf<SharedImportPayload?>(null)

    private val viewModel: SignalBoxViewModel by lazy {
        val app = application as SignalBoxApp
        val metaPrefs = app.getSharedPreferences("signalbox_meta", MODE_PRIVATE)
        ViewModelProvider(
            this,
            SignalBoxViewModel.factory(
                repository = app.repository,
                xuexitongCookieStore = app.xuexitongCookieStore,
                assignmentNamingStore = app.assignmentNamingStore,
                xuexitongSyncClient = app.xuexitongSyncClient,
                scheduleXuexitongSync = { XuexitongSyncWorker.schedulePeriodic(app.applicationContext) },
                cancelXuexitongSync = { XuexitongSyncWorker.cancel(app.applicationContext) },
                isAutoUpdateThrottled = {
                    val lastChecked = metaPrefs.getLong(KEY_LAST_AUTO_UPDATE_CHECK_MS, 0L)
                    lastChecked > 0L && (System.currentTimeMillis() - lastChecked) in 0L until AUTO_UPDATE_INTERVAL_MS
                },
                markAutoUpdateChecked = {
                    metaPrefs.edit().putLong(KEY_LAST_AUTO_UPDATE_CHECK_MS, System.currentTimeMillis()).apply()
                }
            )
        )[SignalBoxViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
        )
        if (savedInstanceState == null) {
            pendingNotificationAction = extractAndConsumeLaunchAction(intent)
            pendingSharedImport = extractAndConsumeSharedPayload(intent)
        }
        setContent {
            SignalBoxTheme {
                SignalBoxHomeScreen(
                    viewModel = viewModel,
                    commandsOpen = commandsOpen,
                    setCommandsOpen = { commandsOpen = it },
                    pendingNotificationAction = pendingNotificationAction,
                    onConsumeNotificationAction = { pendingNotificationAction = null },
                    pendingSharedImport = pendingSharedImport,
                    onConsumeSharedImport = { pendingSharedImport = null }
                )
            }
        }
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_K && (event.isCtrlPressed || event.isMetaPressed)) {
            commandsOpen = true
            return true
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractAndConsumeLaunchAction(intent)?.let { action ->
            pendingNotificationAction = action
        }
        extractAndConsumeSharedPayload(intent)?.let { shared ->
            pendingSharedImport = shared
        }
    }

    private fun extractAndConsumeSharedPayload(intent: Intent?): SharedImportPayload? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val mime = intent.type.orEmpty().lowercase(Locale.ROOT)
        return when {
            mime.startsWith("text/") -> {
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                intent.removeExtra(Intent.EXTRA_TEXT)
                text.takeIf { it.isNotBlank() }?.let { SharedImportPayload.Text(it) }
            }

            mime.startsWith("image/") -> {
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                val uri = streamUri ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                intent.removeExtra(Intent.EXTRA_STREAM)
                if (streamUri == null && uri != null) {
                    intent.clipData = null
                }
                uri?.let { SharedImportPayload.Image(it) }
            }

            else -> null
        }
    }

    private fun extractAndConsumeLaunchAction(intent: Intent?): NotificationLaunchAction? {
        if (intent == null) return null
        val action = intent.getStringExtra(NotificationAlertHelper.EXTRA_OPEN_ACTION)
            ?.takeIf {
                it == NotificationAlertHelper.ACTION_FIX_TRUNCATION ||
                    it == NotificationAlertHelper.ACTION_OPEN_SUSPECTED_UPDATES
            }
            ?: return null

        val courseHint = intent.getStringExtra(NotificationAlertHelper.EXTRA_FIX_COURSE_HINT).orEmpty()
        val sourceName = intent.getStringExtra(NotificationAlertHelper.EXTRA_FIX_SOURCE_NAME).orEmpty()
        intent.removeExtra(NotificationAlertHelper.EXTRA_OPEN_ACTION)
        intent.removeExtra(NotificationAlertHelper.EXTRA_FIX_COURSE_HINT)
        intent.removeExtra(NotificationAlertHelper.EXTRA_FIX_SOURCE_NAME)

        return NotificationLaunchAction(
            action = action,
            courseHint = courseHint,
            sourceName = sourceName
        )
    }

    companion object {
        private const val KEY_LAST_AUTO_UPDATE_CHECK_MS = "last_auto_update_check_ms"
        private const val AUTO_UPDATE_INTERVAL_MS = 12L * 60L * 60L * 1000L
    }
}
