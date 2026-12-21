package com.ironcoreapps.snapvault.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.ironcoreapps.snapvault.R
import com.ironcoreapps.snapvault.data.FileDraft
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Reads shared content and copies it into our own storage **immediately**: the temporary
 * `content://` read permission of a share is not durable and disappears when the sharing app
 * revokes it or the process restarts.
 */
object IncomingCopier {

    data class Part(val file: File, val name: String, val mime: String, val size: Long) {
        fun toDraft() = FileDraft(file.absolutePath, name, mime, size)
    }

    data class Incoming(
        val text: String?,
        val title: String?,
        val parts: List<Part>,
        val errors: List<String>,
    ) {
        val isEmpty: Boolean get() = text.isNullOrBlank() && parts.isEmpty()
        val url: String? get() = com.ironcoreapps.snapvault.data.QueueRecord.extractUrl(text)
    }

    /** Hard ceiling for one shared file while copying (images/videos above the upload limit are shrunk later). */
    const val MAX_SHARED_BYTES = 512L * 1024 * 1024

    /**
     * [cancelled] is polled while copying; when it turns true every partial copy is deleted and
     * [java.util.concurrent.CancellationException] is thrown.
     */
    fun read(context: Context, intent: Intent, cancelled: () -> Boolean = { false }): Incoming {
        // PROCESS_TEXT (selected-text toolbar) has its own extra instead of EXTRA_TEXT.
        val text = (intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
            ?.toString()?.takeIf { it.isNotBlank() }
        val title = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.takeIf { it.isNotBlank() }
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }

        val uris = streamUris(intent)
        if (!AttachmentStream.fitsAttachmentCount(0, uris.size)) {
            return Incoming(null, null, emptyList(), listOf(
                context.getString(R.string.err_attachment_count, AttachmentStream.MAX_ATTACHMENTS),
            ))
        }
        val dir = incomingDir(context)
        val parts = ArrayList<Part>()
        val errors = ArrayList<String>()
        val budget = AttachmentStream.ShareBudget()
        uris.forEach { uri ->
            try {
                parts += copyShared(context, uri, dir, budget, cancelled)
            } catch (e: java.util.concurrent.CancellationException) {
                parts.forEach { it.file.delete() }
                throw e
            } catch (e: Exception) {
                // Only our own fixed texts are shown: a provider's raw message is never passed on.
                errors += context.getString(
                    R.string.err_copy_failed,
                    uri.lastPathSegment ?: "?",
                    when (e) {
                        is TooLarge -> context.getString(
                            R.string.err_share_too_large,
                            SizeMath.mb(AttachmentStream.MAX_TOTAL_SHARE_BYTES),
                        )
                        is ForbiddenUri -> context.getString(R.string.err_uri_refused)
                        is GuardedRead.Busy -> context.getString(R.string.err_provider_busy)
                        is GuardedRead.Stalled -> context.getString(R.string.err_provider_stalled)
                        else -> context.getString(R.string.err_provider_failed)
                    },
                )
            }
        }
        if (cancelled()) {
            parts.forEach { it.file.delete() }
            throw java.util.concurrent.CancellationException("share replaced")
        }
        return Incoming(text, title, parts, errors)
    }

    class TooLarge : IllegalArgumentException("shared file too large")

    class ForbiddenUri : SecurityException("only content:// URIs of other apps are accepted")

    /**
     * Copies a picker result. [pdfOnly] selects the document picker (PDF) vs the media picker
     * (image/video); a PDF is refused while copying once it exceeds [limitBytes].
     */
    fun copyPicked(context: Context, uri: Uri, pdfOnly: Boolean, limitBytes: Long, cancelled: () -> Boolean): Part {
        if (!UriPolicy.isAllowed(uri.scheme, uri.authority, context.packageName)) throw ForbiddenUri()
        val held = java.util.concurrent.atomic.AtomicReference<java.io.Closeable?>()
        val targetRef = java.util.concurrent.atomic.AtomicReference<File?>()
        return GuardedRead.run(
            stallMillis = GuardedRead.STALL_MILLIS,
            cancelled = cancelled,
            abort = { targetRef.get()?.delete() },
            held = held,
        ) { progress -> copyPickedBlocking(context, uri, pdfOnly, limitBytes, held, targetRef, progress) }
    }

    private fun copyPickedBlocking(
        context: Context,
        uri: Uri,
        pdfOnly: Boolean,
        limitBytes: Long,
        held: java.util.concurrent.atomic.AtomicReference<java.io.Closeable?>,
        targetRef: java.util.concurrent.atomic.AtomicReference<File?>,
        progress: () -> Unit,
    ): Part {
        val name = displayName(context, uri)
        progress()
        val providerMime = context.contentResolver.getType(uri)
        val target = File(incomingDir(context), UUID.randomUUID().toString() + "-" + AttachmentNames.sanitize(name))
        targetRef.set(target)
        progress()
        try {
            return GuardedRead.withStream({ context.contentResolver.openInputStream(uri) }, held, progress, target) { stream ->
                val input = stream.buffered()
                input.mark(8)
                val signature = ByteArray(5)
                var n = 0
                while (n < signature.size) {
                    progress()
                    val read = input.read(signature, n, signature.size - n)
                    progress()
                    if (read <= 0) break
                    n += read
                }
                input.reset()
                val fromName = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.ROOT))
                    ?: mimeFromName(name)
                val mime = AttachmentStream.mime(providerMime, fromName, n == 5 && signature.contentEquals("%PDF-".toByteArray()))
                val accepted = if (pdfOnly) mime == "application/pdf" else mime.startsWith("image/") || mime.startsWith("video/")
                if (!accepted) throw AttachmentStream.UnsupportedType()
                target.outputStream().use {
                    if (mime == "application/pdf") {
                        AttachmentStream.copy(input, it, limitBytes, progress)
                    } else {
                        AttachmentStream.copyLimited(input, it, MAX_SHARED_BYTES, TooLarge(), progress)
                    }
                }
                if (target.length() == 0L) throw IllegalArgumentException("Empty file")
                Part(target, name, mime, target.length())
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    /** Deletes the cache copies of an incoming share that was dismissed (saved ones were moved already). */
    fun discard(incoming: Incoming?) {
        incoming?.parts?.forEach { it.file.delete() }
    }

    /**
     * Sweeps orphaned copies left by a process death or a screen left open. Saved captures were moved
     * into the queue, so anything older than [maxAgeHours] here is garbage; fresh files are kept
     * because a large copy in progress has a recent modification time.
     */
    fun sweep(context: Context, maxAgeHours: Long = 6): Int =
        sweepOlderThan(incomingDir(context), System.currentTimeMillis() - maxAgeHours * 60L * 60L * 1000L)

    /**
     * At process start: copies from an earlier process have no owner any more (a cancelled or killed
     * share or note). Run only after the queue recovery, which may still need them.
     */
    fun sweepLeftovers(context: Context, processStartMillis: Long): Int =
        sweepOlderThan(incomingDir(context), processStartMillis - CLOCK_SLACK_MILLIS)

    fun sweepOlderThan(dir: File, thresholdMillis: Long): Int {
        var deleted = 0
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.lastModified() < thresholdMillis && f.delete()) deleted++
        }
        return deleted
    }

    /** File timestamps may be coarser than the clock. */
    private const val CLOCK_SLACK_MILLIS = 2_000L

    fun mimeFromName(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic", "heif" -> "image/heic"
        "bmp" -> "image/bmp"
        "mp4", "m4v" -> "video/mp4"
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "pdf" -> "application/pdf"
        "txt", "md" -> "text/plain"
        else -> "application/octet-stream"
    }

    private fun incomingDir(context: Context): File = File(context.cacheDir, "incoming").apply { mkdirs() }

    // Raw read on purpose: that is the only way to tell Uri from ArrayList<Uri>; the typed
    // getters are deprecated on API 33+ and warn on a type mismatch.
    @Suppress("DEPRECATION")
    private fun streamUris(intent: Intent): List<Uri> {
        val uris = ArrayList<Uri>()
        when (val raw = intent.extras?.get(Intent.EXTRA_STREAM)) {
            is Uri -> uris += raw
            is ArrayList<*> -> raw.forEach { if (it is Uri) uris += it }
            else -> Unit
        }
        return uris.distinct()
    }

    private fun copyShared(
        context: Context,
        uri: Uri,
        dir: File,
        budget: AttachmentStream.ShareBudget,
        cancelled: () -> Boolean,
    ): Part {
        // The share activity is exported: file:// (our private files) and our own providers are off limits.
        if (!UriPolicy.isAllowed(uri.scheme, uri.authority, context.packageName)) throw ForbiddenUri()
        // Every provider call (name, type, open, read) can block: all of it runs under the guard.
        val held = java.util.concurrent.atomic.AtomicReference<java.io.Closeable?>()
        val targetRef = java.util.concurrent.atomic.AtomicReference<File?>()
        val remaining = budget.remaining
        val part = GuardedRead.run(
            stallMillis = GuardedRead.STALL_MILLIS,
            cancelled = cancelled,
            abort = { targetRef.get()?.delete() },
            held = held,
        ) { progress ->
            val name = displayName(context, uri)
            progress()
            val mime = context.contentResolver.getType(uri) ?: mimeFromName(name)
            val target = File(dir, UUID.randomUUID().toString() + "-" + AttachmentNames.sanitize(name))
            targetRef.set(target)
            progress()
            GuardedRead.copyToFile(
                open = { context.contentResolver.openInputStream(uri) },
                target = target,
                maxBytes = remaining,
                tooLarge = TooLarge(),
                held = held,
                progress = progress,
            )
            Part(target, name, mime, target.length())
        }
        budget.consume(part.size)
        return part
    }

    private fun displayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) c.getString(i)?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "file"
    }
}
