package com.signalbox.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import com.signalbox.app.data.xuexitong.XuexitongSyncWorker
import com.signalbox.app.ui.SignalBoxViewModel
import com.signalbox.app.ui.screen.SignalBoxHomeScreen
import com.signalbox.app.ui.theme.SignalBoxTheme

class MainActivity : ComponentActivity() {

    private val viewModel: SignalBoxViewModel by lazy {
        val app = application as SignalBoxApp
        ViewModelProvider(
            this,
            SignalBoxViewModel.factory(
                repository = app.repository,
                xuexitongCookieStore = app.xuexitongCookieStore,
                xuexitongSyncClient = app.xuexitongSyncClient,
                scheduleXuexitongSync = { XuexitongSyncWorker.schedulePeriodic(app.applicationContext) },
                cancelXuexitongSync = { XuexitongSyncWorker.cancel(app.applicationContext) }
            )
        )[SignalBoxViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SignalBoxTheme {
                SignalBoxHomeScreen(viewModel = viewModel)
            }
        }
    }
}
