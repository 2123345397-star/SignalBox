package com.signalbox.app

import android.app.Application
import com.signalbox.app.data.local.SignalBoxDatabase
import com.signalbox.app.data.repository.SignalRepository
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.app.data.xuexitong.XuexitongSyncWorker
import com.signalbox.app.service.NotificationAlertHelper

class SignalBoxApp : Application() {

    val database: SignalBoxDatabase by lazy {
        SignalBoxDatabase.create(applicationContext)
    }

    val repository: SignalRepository by lazy {
        val prefs = getSharedPreferences("signalbox_meta", MODE_PRIVATE)
        SignalRepository(
            database = database,
            signalDao = database.signalDao(),
            pendingMergeDao = database.pendingMergeDao(),
            hasSeededDemo = { prefs.getBoolean(KEY_DEMO_SEEDED, false) },
            markDemoSeeded = { prefs.edit().putBoolean(KEY_DEMO_SEEDED, true).apply() }
        )
    }

    val xuexitongCookieStore: XuexitongCookieStore by lazy {
        XuexitongCookieStore(applicationContext)
    }

    val xuexitongSyncClient: XuexitongSyncClient by lazy {
        XuexitongSyncClient()
    }

    override fun onCreate() {
        super.onCreate()
        NotificationAlertHelper.ensureChannels(applicationContext)
        if (xuexitongCookieStore.hasValidSession()) {
            XuexitongSyncWorker.schedulePeriodic(applicationContext)
        }
    }

    companion object {
        private const val KEY_DEMO_SEEDED = "demo_seeded"
    }
}
