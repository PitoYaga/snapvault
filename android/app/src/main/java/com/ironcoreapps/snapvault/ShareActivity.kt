package com.ironcoreapps.snapvault

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.ironcoreapps.snapvault.core.Format
import com.ironcoreapps.snapvault.core.IncomingCopier
import com.ironcoreapps.snapvault.core.LOG_TAG
import com.ironcoreapps.snapvault.core.UploadWorker
import com.ironcoreapps.snapvault.core.errorKind
import com.ironcoreapps.snapvault.data.QueueRecord
import com.ironcoreapps.snapvault.data.QueueStore
import com.ironcoreapps.snapvault.ui.ShareScreen
import com.ironcoreapps.snapvault.ui.SnapvaultTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Target of the share sheet. Copies the shared content into our own storage right away (the
 * share's read permission is not durable), shows the optional "reason" field and queues the capture.
 */
class ShareActivity : ComponentActivity() {

    private var preparing by mutableStateOf(true)
    private var incoming by mutableStateOf<IncomingCopier.Incoming?>(null)

    private var readJob: Job? = null
    private var saveJob: Job? = null

    /** A second share that arrived while the first one was being saved. */
    private var deferred: Intent? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SnapvaultTheme {
                ShareScreen(
                    preparing = preparing,
                    incoming = incoming,
                    save = ::save,
                    cancel = { finish() },
                )
            }
        }
        read(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (saveJob?.isActive == true) {
            deferred = intent // the running save is not disturbed; this share is read right after it
        } else {
            read(intent)
        }
    }

    /**
     * Removes cache copies when the user cancels or after saving. `isFinishing` keeps them across a
     * configuration change, when the screen is rebuilt and still needs them. After a process death
     * `onDestroy` never runs; [IncomingCopier.sweep] cleans those leftovers.
     */
    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            readJob?.cancel() // the copy loop stops and deletes its own partial files
            IncomingCopier.discard(incoming)
        }
    }

    /**
     * Reads the shared content. A read still running for an earlier share is cancelled first and
     * the files of the previous share are deleted, so shares never mix or overwrite each other.
     */
    private fun read(intent: Intent) {
        preparing = true
        // Diagnostics: what did the share actually contain (types only, never the content).
        Log.d(LOG_TAG, "share intent: action=${intent.action} type=${intent.type} extras=" +
            intent.extras?.keySet()?.joinToString().orEmpty())
        val previous = readJob
        val replaced = incoming
        incoming = null
        readJob = lifecycleScope.launch {
            previous?.cancelAndJoin()
            withContext(NonCancellable + Dispatchers.IO) { IncomingCopier.discard(replaced) }
            val result = withContext(Dispatchers.IO) {
                val job = currentCoroutineContext()
                runCatching { IncomingCopier.read(applicationContext, intent) { !job.isActive } }
            }
            if (result.exceptionOrNull() is java.util.concurrent.CancellationException) return@launch
            incoming = result.getOrNull()
            // Never log URIs, file names or provider messages: only counts and the error kind.
            result.getOrNull()?.errors?.size?.takeIf { it > 0 }?.let { Log.w(LOG_TAG, "read problems: $it") }
            preparing = false
            result.exceptionOrNull()?.let {
                Log.w(LOG_TAG, "content could not be read: ${errorKind(it)}")
                Toast.makeText(
                    this@ShareActivity,
                    getString(R.string.toast_content_unreadable, getString(R.string.err_provider_failed)),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    /** The sharing app, when Android tells us (`android-app://<package>`). The package name is used as the label. */
    private fun sourceApp(): String? {
        val ref = referrer ?: return null
        if (ref.scheme != "android-app") return null
        val pkg = ref.host?.takeIf { it.isNotBlank() && it != packageName } ?: return null
        return runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }

    private fun save(reason: String) {
        if (saveJob?.isActive == true || readJob?.isActive == true) return
        val content = incoming ?: return
        preparing = true
        val record = QueueRecord.newCapture(
            text = content.text,
            title = content.title ?: content.parts.firstOrNull()?.name
                ?: if (content.url == null) Format.titleFromText(content.text) else null,
            note = reason,
            sourceApp = sourceApp(),
            drafts = content.parts.map { it.toDraft() },
        )
        saveJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { QueueStore(applicationContext).add(record) } }
            preparing = false
            if (result.isSuccess) {
                Toast.makeText(this@ShareActivity, R.string.toast_saved, Toast.LENGTH_SHORT).show()
                incoming = null // moved into the queue; nothing left to discard
                withContext(Dispatchers.IO) { UploadWorker.start(applicationContext) } // offline: WorkManager waits
                val next = deferred
                deferred = null
                if (next != null) read(next) else finish()
            } else {
                Toast.makeText(
                    this@ShareActivity,
                    getString(R.string.toast_save_failed, result.exceptionOrNull()?.message.orEmpty()),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
}
