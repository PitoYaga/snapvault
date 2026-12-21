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
