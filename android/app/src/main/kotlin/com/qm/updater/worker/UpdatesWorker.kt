package com.qm.updater.worker

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.qm.updater.prefs.IgnoredAppsStore
import com.qm.updater.prefs.Prefs
import com.qm.updater.repository.UpdatesRepository
import com.qm.updater.util.ApkCache
import com.qm.updater.util.AutomationRunner
import com.qm.updater.util.Downloader
import com.qm.updater.util.SessionInstaller
import com.qm.updater.util.UpdatesNotification
import com.qm.updater.util.millisUntilHour
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * 定时自动化任务（检查更新 / 自动下载 / 自动静默安装）。
 *
 * 通过 WorkManager 持久调度：应用被杀或重启后仍会按间隔执行；网络、充电、
 * 电量约束由系统统一守护，失败按指数退避重试。执行逻辑全部委托给 [AutomationRunner]。
 */
class UpdatesWorker(
    context: Context,
    workerParams: WorkerParameters
): CoroutineWorker(context, workerParams), KoinComponent {

    companion object: KoinComponent {
        private const val TAG = "UpdatesWorker"
        private const val NOW_WORK = "$TAG-now"
        private val prefs: Prefs by inject()

        fun cancel(workManager: WorkManager) {
            workManager.cancelUniqueWork(TAG)
            workManager.cancelUniqueWork(NOW_WORK)
        }

        fun launch(workManager: WorkManager) {
            if (!prefs.enableAlarm.get()) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (prefs.alarmWifiOnly.get()) NetworkType.UNMETERED else NetworkType.CONNECTED
                )
                .setRequiresCharging(prefs.alarmChargingOnly.get())
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<UpdatesWorker>(getDays(), TimeUnit.DAYS)
                .setInitialDelay(
                    (millisUntilHour(prefs.alarmHour.get()) + randomDelay()).coerceAtLeast(0L),
                    TimeUnit.MILLISECONDS
                )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            workManager.enqueueUniquePeriodicWork(TAG, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        /** 立即执行一次（设置页「立即运行」）：不受设定时刻与充电约束，但仍要求网络可用。 */
        fun runNow(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<UpdatesWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setInputData(workDataOf("manual" to true))
                .build()
            workManager.enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.REPLACE, request)
        }

        private fun randomDelay() = if (prefs.useApkMirror.get())
            Random.nextLong(0, 59 * 60 * 1_000)
        else
            Random.nextLong(-5 * 60 * 1_000, 5 * 60 * 1_000)

        private fun getDays() = when(prefs.alarmFrequency.get()) {
            0 -> 1L
            1 -> 3L
            2 -> 7L
            else -> 1L
        }
    }

    private val updatesRepository: UpdatesRepository by inject()
    private val notification: UpdatesNotification by inject()
    private val downloader: Downloader by inject()
    private val cache: ApkCache by inject()
    private val installer: SessionInstaller by inject()
    private val ignoredStore: IgnoredAppsStore by inject()

    override suspend fun doWork(): Result {
        return try {
            AutomationRunner.run(
                context = applicationContext,
                prefs = prefs,
                repository = updatesRepository,
                downloader = downloader,
                cache = cache,
                installer = installer,
                ignoredStore = ignoredStore,
                notification = notification
            )
            Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.e(TAG, "定时检查更新失败。", t)
            Result.retry()
        }
    }

}