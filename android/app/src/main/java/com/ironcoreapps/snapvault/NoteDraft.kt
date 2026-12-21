package com.ironcoreapps.snapvault

import android.app.Application
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ironcoreapps.snapvault.core.AttachmentStream
import com.ironcoreapps.snapvault.core.Format
import com.ironcoreapps.snapvault.core.IncomingCopier
import com.ironcoreapps.snapvault.core.LOG_TAG
import com.ironcoreapps.snapvault.core.SizeMath
import com.ironcoreapps.snapvault.core.UploadWorker
import com.ironcoreapps.snapvault.data.QueueRecord
import com.ironcoreapps.snapvault.data.QueueStore
import com.ironcoreapps.snapvault.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The note draft and its running IO survive Activity re-creation (rotation). */
class NoteDraft(application: Application) : AndroidViewModel(application) {
    var open by mutableStateOf(false)
        private set
    var text by mutableStateOf("")
    var attachments by mutableStateOf<List<IncomingCopier.Part>>(emptyList())
        private set
    var copying by mutableStateOf(false)
        private set
    private var saving by mutableStateOf(false)
    val busy get() = copying || saving
    private val context get() = getApplication<Application>()

    fun show() { if (!busy) open = true }

    fun attach(uris: List<Uri>, pdfOnly: Boolean) {
        if (!open || busy || uris.isEmpty()) return
        val selected = uris.distinct()
        if (!AttachmentStream.fitsAttachmentCount(attachments.size, selected.size)) {
            toast(context.getString(R.string.err_attachment_count, AttachmentStream.MAX_ATTACHMENTS))
            return
        }
        copying = true
        viewModelScope.launch {
            val accepted = mutableListOf<IncomingCopier.Part>()
            val problems = mutableListOf<String>()
            var handedOver = false
            val limit = Settings(context).maxFileBytes
            try {
                withContext(Dispatchers.IO) {
                    for (uri in selected) {
                        val job = currentCoroutineContext()
                        job.ensureActive()
                        try {
                            accepted += IncomingCopier.copyPicked(context, uri, pdfOnly, limit) { !job.isActive }
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            Log.w(LOG_TAG, "picked file could not be copied: ${e.javaClass.simpleName}")
                            problems += when (e) {
                                is AttachmentStream.PdfTooLarge -> context.getString(R.string.err_pdf_too_large, SizeMath.mb(limit))
                                is AttachmentStream.UnsupportedType -> context.getString(R.string.err_unsupported)
                                is com.ironcoreapps.snapvault.core.GuardedRead.Busy -> context.getString(R.string.err_provider_busy)
                                is com.ironcoreapps.snapvault.core.GuardedRead.Stalled -> context.getString(R.string.err_provider_stalled)
                                else -> context.getString(R.string.err_unreadable)
                            }
                        }
                    }
                }
                attachments = attachments + accepted
                handedOver = true
                problems.distinct().forEach { toast(it) }
            } finally {
                if (!handedOver) withContext(NonCancellable + Dispatchers.IO) { accepted.forEach { it.file.delete() } }
                copying = false
            }
        }
    }

    fun remove(index: Int) {
        if (busy) return
        val part = attachments.getOrNull(index) ?: return
        attachments = attachments.filterIndexed { i, _ -> i != index }
        viewModelScope.launch(Dispatchers.IO) { part.file.delete() }
    }

    fun cancel() {
        if (busy) return
        val discarded = attachments
        attachments = emptyList()
        text = ""
        open = false
        viewModelScope.launch(Dispatchers.IO) { discarded.forEach { it.file.delete() } }
    }

    fun save() {
        val clean = text.trim()
        if (!open || busy || (clean.isEmpty() && attachments.isEmpty())) return
        saving = true
        val record = QueueRecord.newCapture(
            text = clean,
            title = attachments.firstOrNull()?.name ?: Format.titleFromText(clean),
            note = "",
            sourceApp = null,
            drafts = attachments.map { it.toDraft() },
        )
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { runCatching { QueueStore(context).add(record) } }
                if (result.isSuccess) {
                    attachments = emptyList()
                    text = ""
                    open = false
                    toast(context.getString(R.string.toast_note_saved))
                    withContext(Dispatchers.IO) { UploadWorker.start(context) }
                } else {
                    // Kind only: exception messages may contain file names.
                    Log.w(LOG_TAG, "note could not be saved: ${com.ironcoreapps.snapvault.core.errorKind(result.exceptionOrNull())}")
                    toast(context.getString(R.string.toast_note_failed, result.exceptionOrNull()?.message.orEmpty()))
                }
            } finally {
                saving = false
            }
        }
    }

    private fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
}
