package com.signalbox.app.data.xuexitong

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.signalbox.app.SignalBoxApp
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * 后台定期同步超星学习通未提交作业（每 6 小时 ±1h 弹性窗口，有网且非低电量时执行）。
 */
class XuexitongSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SignalBoxApp ?: return Result.failure()
        val cookieStore = app.xuexitongCookieStore
        val (expectedVersion, cookie) = cookieStore.readSessionSnapshot()
        if (!XuexitongCookieStore.hasAuthCookies(cookie)) {
            return Result.success()
        }

        val lastSyncMillis = cookieStore.getLastSyncTimeMillis()
        if (lastSyncMillis != null) {
            val elapsed = System.currentTimeMillis() - lastSyncMillis
            if (elapsed in 0L until MIN_BACKGROUND_SYNC_GAP_MS) {
                return Result.success()
            }
        }

        return try {
            when (val syncResult = app.xuexitongSyncClient.syncUnsubmittedAssignments(cookie!!)) {
                is XuexitongSyncResult.Success -> {
                    if (syncResult.items.isNotEmpty() &&
                        cookieStore.sessionState.value.sessionVersion == expectedVersion
                    ) {
                        app.repository.importSignals(syncResult.items)
                    }
                    cookieStore.setLastSyncTimeMillisIfVersionMatches(
                        expectedVersion = expectedVersion,
                        epochMillis = System.currentTimeMillis()
                    )
                    Result.success()
                }
                is XuexitongSyncResult.SessionExpired -> {
                    if (cookieStore.clearSessionIfVersionMatches(expectedVersion)) {
                        cancel(applicationContext)
                    }
                    Result.success()
                }
                is XuexitongSyncResult.NetworkError -> {
                    if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "signalbox_xuexitong_periodic_sync"
        private const val PREFS_NAME = "signalbox_sync_worker"
        private const val KEY_CONFIG_VERSION = "config_version"
        private const val WORKER_CONFIG_VERSION = 2
        private const val SYNC_INTERVAL_HOURS = 6L
        private const val FLEX_INTERVAL_HOURS = 1L
        private const val BACKOFF_MINUTES = 15L
        private const val MIN_BACKGROUND_SYNC_GAP_MS = 2L * 60L * 60L * 1000L
        private const val MAX_RETRY_ATTEMPTS = 2

        fun ensurePeriodicScheduledIfNeeded(context: Context, hasSession: Boolean) {
            if (!hasSession) return
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getInt(KEY_CONFIG_VERSION, 0) == WORKER_CONFIG_VERSION) {
                return
            }
            schedulePeriodic(appContext)
        }

        fun schedulePeriodic(context: Context) {
            val appContext = context.applicationContext
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<XuexitongSyncWorker>(
                SYNC_INTERVAL_HOURS,
                TimeUnit.HOURS,
                FLEX_INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_CONFIG_VERSION, WORKER_CONFIG_VERSION)
                .apply()
        }

        fun cancel(context: Context) {
            val appContext = context.applicationContext
            WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK_NAME)
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_CONFIG_VERSION)
                .apply()
        }
    }
}
