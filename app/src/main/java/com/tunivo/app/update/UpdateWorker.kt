package com.tunivo.app.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tunivo.app.TunivoApplication
import java.util.concurrent.TimeUnit

/**
 * Deferrable background check. Android decides when it runs, so it is a convenience only: enforcement does not
 * depend on it, because the launch and foreground checks and the persisted lock cover every other path.
 */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as TunivoApplication).container
        container.updateManager.check(CheckTrigger.BACKGROUND)
        return Result.success()
    }

    companion object {
        private const val NAME = "tunivo_update_check"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
