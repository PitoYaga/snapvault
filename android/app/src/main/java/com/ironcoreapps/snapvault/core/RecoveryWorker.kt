package com.ironcoreapps.snapvault.core

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Periodic safety net: recovers the queue without the app being opened, e.g. when the process died
 * between saving a capture and scheduling its upload.
 */
class RecoveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        UploadWorker.start(applicationContext, ExistingWorkPolicy.KEEP)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "snapvault-recovery"

        /** The shortest interval WorkManager allows. */
        const val INTERVAL_MINUTES = 15L

        fun request(): PeriodicWorkRequest =
            PeriodicWorkRequestBuilder<RecoveryWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()

        fun schedule(context: Context) {
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request())
        }
    }
}
