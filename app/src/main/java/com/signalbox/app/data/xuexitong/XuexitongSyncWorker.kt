package com.signalbox.app.data.xuexitong

import android.content.Context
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
 * 后台定期同步超星学习通未提交作业（每 6 小时，在有网络连接时执行）。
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
                    Result.retry()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "signalbox_xuexitong_periodic_sync"
        private const val SYNC_INTERVAL_HOURS = 6L

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<XuexitongSyncWorker>(
                SYNC_INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
