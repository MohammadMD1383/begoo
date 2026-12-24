package app.begoo.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.begoo.graph
import java.util.concurrent.TimeUnit

/** Checks for updates every so often, in the background. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    data class Plan(val enabled: Boolean, val everyDays: Int, val wifiOnly: Boolean)

    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        val settings = graph.settings.current()
        if (!settings.autoCheckUpdates) return Result.success()
        if (!graph.updater.check()) return if (runAttemptCount < MAX_TRIES) Result.retry() else Result.success()
        if (settings.autoInstallUpdates) graph.updater.installAll()
        return Result.success()
    }

    companion object {
        private const val NAME = "updates"
        private const val MAX_TRIES = 3

        fun schedule(context: Context, plan: Plan) {
            val work = WorkManager.getInstance(context)
            if (!plan.enabled) {
                work.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(plan.everyDays.toLong(), TimeUnit.DAYS)
                .setInitialDelay(1, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (plan.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
