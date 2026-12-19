package com.signalbox.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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

class MainActivity : ComponentActivity() {

    private var pendingNotificationAction by mutableStateOf<NotificationLaunchAction?>(null)

    private val viewModel: SignalBoxViewModel by lazy {
        val app = application as SignalBoxApp
        ViewModelProvider(
            this,
            SignalBoxViewModel.factory(
                repository = app.repository,
                xuexitongCookieStore = app.xuexitongCookieStore,
                assignmentNamingStore = app.assignmentNamingStore,
                xuexitongSyncClient = app.xuexitongSyncClient,
                scheduleXuexitongSync = { XuexitongSyncWorker.schedulePeriodic(app.applicationContext) },
                cancelXuexitongSync = { XuexitongSyncWorker.cancel(app.applicationContext) }
            )
        )[SignalBoxViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pendingNotificationAction = extractAndConsumeLaunchAction(intent)
        }
        setContent {
            SignalBoxTheme {
                SignalBoxHomeScreen(
                    viewModel = viewModel,
                    pendingNotificationAction = pendingNotificationAction,
                    onConsumeNotificationAction = { pendingNotificationAction = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractAndConsumeLaunchAction(intent)?.let { action ->
            pendingNotificationAction = action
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
}
