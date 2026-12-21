package dev.aidict.app

import android.content.Context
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
import dev.aidict.sync.SyncException
import java.util.concurrent.TimeUnit

/** GitHub 同步：应用回到前台时同步一次，另有每 6 小时的定时同步。 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        if (!c.settings.current.syncEnabled) return Result.success()
        val client = c.syncClient() ?: return Result.success()
        return try {
            val r = client.sync()
            c.user.kvPut("sync_last", "${System.currentTimeMillis()}|ok|${r.pulled}|${r.pushed}")
            Result.success(workDataOf("pulled" to r.pulled, "pushed" to r.pushed))
        } catch (e: SyncException) {
            c.user.kvPut("sync_last", "${System.currentTimeMillis()}|error|${e.message}")
            if (e.code == 401 || e.code == 403 || e.code == 404) Result.failure() else Result.retry()
        } catch (e: Exception) {
            c.user.kvPut("sync_last", "${System.currentTimeMillis()}|error|${e.message}")
            Result.retry()
        }
    }

    companion object {
        private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun syncSoon(context: Context) {
            if (!context.container.settings.current.syncEnabled) return
            WorkManager.getInstance(context).enqueueUniqueWork(
                "sync-now", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(net).setInitialDelay(3, TimeUnit.SECONDS).build(),
            )
        }

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) { wm.cancelUniqueWork("sync-periodic"); return }
            wm.enqueueUniquePeriodicWork(
                "sync-periodic", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).setConstraints(net).build(),
            )
        }
    }
}
