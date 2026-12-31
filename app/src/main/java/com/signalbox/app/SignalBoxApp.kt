package com.signalbox.app

import android.app.Application
import com.signalbox.app.data.local.AssignmentNamingStore
import com.signalbox.app.data.local.ReminderPreferencesStore
import com.signalbox.app.data.local.SignalBoxDatabase
import com.signalbox.app.data.local.StudyAssistantStore
import com.signalbox.app.data.local.StudyHistoryStore
import com.signalbox.app.data.repository.SignalRepository
import com.signalbox.app.data.study.StudyAssistantClient
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.app.data.xuexitong.XuexitongSyncWorker
import com.signalbox.app.reminder.ReminderScheduler
import com.signalbox.app.service.NotificationAlertHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

class SignalBoxApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rescheduleMutex = Mutex()
    private val debounceLock = Any()
    private var rescheduleDebounceJob: Job? = null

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
            markDemoSeeded = { prefs.edit().putBoolean(KEY_DEMO_SEEDED, true).apply() },
            onSignalsChanged = ::triggerReminderReschedule
        )
    }

    val xuexitongCookieStore: XuexitongCookieStore by lazy {
        XuexitongCookieStore(applicationContext)
    }

    val xuexitongSyncClient: XuexitongSyncClient by lazy {
        XuexitongSyncClient()
    }

    val assignmentNamingStore: AssignmentNamingStore by lazy {
        AssignmentNamingStore(applicationContext)
    }

    val reminderPreferencesStore: ReminderPreferencesStore by lazy {
        ReminderPreferencesStore(applicationContext)
    }

    val studyAssistantStore: StudyAssistantStore by lazy {
        StudyAssistantStore(applicationContext)
    }

    val studyAssistantClient: StudyAssistantClient by lazy {
        StudyAssistantClient()
    }

    val studyHistoryStore: StudyHistoryStore by lazy {
        StudyHistoryStore(applicationContext)
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            NotificationAlertHelper.ensureChannels(applicationContext)
            ReminderScheduler.ensureReminderChannels(applicationContext)
            rescheduleRemindersNow(force = false)
            XuexitongSyncWorker.ensurePeriodicScheduledIfNeeded(
                context = applicationContext,
                hasSession = xuexitongCookieStore.hasStoredEncryptedCookie()
            )
        }
    }

    fun triggerReminderReschedule() {
        synchronized(debounceLock) {
            rescheduleDebounceJob?.cancel()
            rescheduleDebounceJob = appScope.launch {
                delay(RESCHEDULE_DEBOUNCE_MS)
                rescheduleRemindersNow(force = false)
            }
        }
    }

    suspend fun rescheduleRemindersNow(force: Boolean = false) {
        synchronized(debounceLock) {
            rescheduleDebounceJob?.cancel()
            rescheduleDebounceJob = null
        }
        withContext(Dispatchers.IO) {
            try {
                rescheduleMutex.withLock {
                    val allSignals = repository.getAllSignalsOnce()
                    ReminderScheduler.rescheduleAll(
                        context = applicationContext,
                        items = allSignals,
                        now = LocalDateTime.now(),
                        force = force
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 避免后台闹钟重算异常影响主流程
            }
        }
    }

    companion object {
        private const val KEY_DEMO_SEEDED = "demo_seeded"
        private const val RESCHEDULE_DEBOUNCE_MS = 350L
    }
}
