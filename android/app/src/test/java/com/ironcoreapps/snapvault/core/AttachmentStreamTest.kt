package com.ironcoreapps.snapvault.core

import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AttachmentStreamTest {

    private val limit = SizeMath.limitBytes(SizeMath.DEFAULT_MAX_FILE_MB)

    /** A stream of [size] zero bytes that never allocates the whole file. */
    private fun source(size: Long) = object : InputStream() {
        var remaining = size
        override fun read(): Int = if (remaining-- > 0) 0 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = minOf(len.toLong(), remaining).toInt()
            remaining -= n
            return n
        }
    }

    private class Counter : OutputStream() {
        var size = 0L
        var largestChunk = 0
        override fun write(b: Int) { size++ }
        override fun write(b: ByteArray, off: Int, len: Int) {
            size += len
            largestChunk = maxOf(largestChunk, len)
        }
    }

    @Test
    fun aPdfExactlyAtTheCeilingIsAccepted() {
        val out = Counter()
        AttachmentStream.copy(source(limit), out, limit)
        assertEquals(limit, out.size)
        assertTrue("copying must stream, not buffer the file", out.largestChunk <= 8192)
    }

    @Test
    fun aPdfOneByteOverIsRefusedBeforeItIsWritten() {
        val out = Counter()
        try {
            AttachmentStream.copy(source(limit + 1), out, limit)
            fail("expected PdfTooLarge")
        } catch (e: AttachmentStream.PdfTooLarge) {
            assertTrue(out.size <= limit)
        }
    }

    @Test
    fun largeNonPdfFilesAreNotCappedWhileCopying() {
        val out = Counter()
        AttachmentStream.copy(source(limit * 3), out, null)
        assertEquals(limit * 3, out.size)
    }

    @Test
    fun mimeFallsBackToTheNameOrThePdfSignature() {
        assertEquals("application/pdf", AttachmentStream.mime("application/octet-stream", "application/pdf", false))
        assertEquals("application/pdf", AttachmentStream.mime(null, "application/octet-stream", true))
        assertEquals("image/jpeg", AttachmentStream.mime(" IMAGE/JPEG; charset=binary ", "application/pdf", false))
        assertEquals("video/mp4", AttachmentStream.mime(null, "video/mp4", false))
        assertEquals("application/zip", AttachmentStream.mime("application/zip", "application/pdf", false))
    }
}
