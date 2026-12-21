package com.ironcoreapps.snapvault.core

import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

/** Copying of picked attachments: memory use is independent of file size; PDFs are capped while reading. */
object AttachmentStream {

    /** A PDF cannot be shrunk, so it is refused as soon as it exceeds [limitBytes]. */
    class PdfTooLarge(val limitBytes: Long) : IllegalArgumentException("PDF exceeds ${SizeMath.mb(limitBytes)}")

    class UnsupportedType : IllegalArgumentException("Unsupported file type")

    fun mime(provider: String?, fromName: String, pdfSignature: Boolean): String {
        val type = provider?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        return when (type) {
            null, "", "application/octet-stream", "binary/octet-stream", "application/binary" ->
                if (pdfSignature) "application/pdf" else fromName
            else -> type
        }
    }

    /**
     * Copies at most [maxBytes]: the first byte over the ceiling throws [tooLarge] while streaming, so a
     * hostile or huge source never fills the disk. [checkpoint] runs once per chunk (cancellation hook).
     */
    fun copyLimited(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long,
        tooLarge: Exception,
        checkpoint: () -> Unit = {},
    ) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            checkpoint()
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw tooLarge
            output.write(buffer, 0, read)
        }
    }

    /** Ceiling for all files of one share together. */
    const val MAX_TOTAL_SHARE_BYTES = 200_000_000L

    /** Shared byte budget of one share: each completed file uses up part of [total]. */
    class ShareBudget(private val total: Long = MAX_TOTAL_SHARE_BYTES) {
        private var used = 0L

        /** Copies within what is left; a failed copy does not count against the budget. */
        fun copy(input: InputStream, output: OutputStream, tooLarge: Exception, checkpoint: () -> Unit = {}) {
            var written = 0L
            val counting = object : java.io.FilterOutputStream(output) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    out.write(b, off, len)
                    written += len
                }
            }
            copyLimited(input, counting, total - used, tooLarge, checkpoint)
            used += written
        }
    }

    /** Copies [input] to [output]; with [pdfLimitBytes] set, stops (throwing) once more bytes than that are read. */
    fun copy(input: InputStream, output: OutputStream, pdfLimitBytes: Long?) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (pdfLimitBytes != null && total > pdfLimitBytes) throw PdfTooLarge(pdfLimitBytes)
            output.write(buffer, 0, read)
        }
    }
}
