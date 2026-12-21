package com.ironcoreapps.snapvault

import android.app.Application
import android.util.Log
import androidx.work.ExistingWorkPolicy
import com.ironcoreapps.snapvault.core.IncomingCopier
import com.ironcoreapps.snapvault.core.LOG_TAG
import com.ironcoreapps.snapvault.core.RecoveryWorker
import com.ironcoreapps.snapvault.core.UploadWorker
import kotlin.concurrent.thread

/**
 * Recovery on every process start: a capture saved just before the process died may have no scheduled
 * upload (the queue write and the WorkManager enqueue are two separate steps). Anything pending in the
 * queue is handed to WorkManager again; enqueueing is unique, so a worker that already exists is not
 * duplicated. Orphaned share copies are removed afterwards, and [RecoveryWorker] repeats the recovery
 * periodically without the app being opened.
 */
class SnapvaultApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val startedAt = System.currentTimeMillis()
        thread(name = "snapvault-recover", isDaemon = true) {
            runCatching {
                UploadWorker.start(applicationContext, ExistingWorkPolicy.KEEP)
                IncomingCopier.sweepLeftovers(applicationContext, startedAt)
            }.onFailure { Log.w(LOG_TAG, "queue recovery failed: ${it.javaClass.simpleName}") }
            runCatching { RecoveryWorker.schedule(applicationContext) }
                .onFailure { Log.w(LOG_TAG, "periodic recovery not scheduled: ${it.javaClass.simpleName}") }
        }
    }
}
