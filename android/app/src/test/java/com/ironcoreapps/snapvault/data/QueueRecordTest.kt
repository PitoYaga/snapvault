package com.ironcoreapps.snapvault.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueRecordTest {

    private val now = 1_767_270_600L // 2026-01-01T12:30:00Z

    private fun capture(text: String?, drafts: List<FileDraft> = emptyList(), note: String = "") =
        QueueRecord.newCapture(text, null, note, null, drafts, now, "a1b2c3d4")

    @Test
    fun idsAndDirectoryFollowTheSpecFormats() {
        val record = capture("hello")
        assertEquals("a1b2c3d4", record.captureId)
        assertEquals("20260101T123000Z-a1b2c3d4", record.dirName)
        assertEquals(now, record.createdAt)
    }

    @Test
    fun aSingleUrlBecomesAUrlCapture() {
        assertEquals("url", capture("https://example.com/x?y=1").kind)
        assertEquals("url", capture("  http://example.com  \n").kind)
        assertEquals("https://example.com/x", capture("  https://example.com/x \n").url)
    }

    @Test
    fun textThatMerelyContainsAUrlIsATextCapture() {
        assertEquals("text", capture("read https://example.com/x later").kind)
        assertEquals("text", capture("https://example.com/x and more").kind)
        assertNull(capture("ftp://example.com/x").url)
    }

    @Test
    fun filesOnlyIsAFileCapture() {
        val record = capture(null, listOf(FileDraft("/tmp/a", "a.jpg", "image/jpeg", 10)))
        assertEquals("file", record.kind)
    }

    @Test
    fun attachmentNamesAreSanitizedAndMadeUnique() {
        val record = capture(
            null,
            listOf(
                FileDraft("/tmp/1", "IMG 1.jpg", "image/jpeg", 1),
                FileDraft("/tmp/2", "img_1.JPG", "image/jpeg", 1),
                FileDraft("/tmp/3", "img_1.jpg", "image/jpeg", 1),
                FileDraft("/tmp/4", "READY", "application/octet-stream", 1),
            ),
        )
        val names = record.files.map { it.name }
        assertEquals(names.map { it.lowercase() }.toSet().size, names.size)
        assertTrue(names.none { it.lowercase() in setOf("ready", "capture.json", "error.md") })
        assertTrue(names.none { it.contains('/') || it.contains(' ') })
    }

    @Test
    fun blankMimeFallsBackToOctetStream() {
        assertEquals("application/octet-stream", capture(null, listOf(FileDraft("/tmp/a", "a", " ", 1))).files.single().mime)
    }

    @Test
    fun noteAndTextAreTrimmedAndEmptyOptionsDropped() {
        val record = QueueRecord.newCapture("  hi  ", "  ", "  why  ", " ", emptyList(), now, "a1b2c3d4")
        assertEquals("hi", record.text)
        assertEquals("why", record.note)
        assertNull(record.title)
        assertNull(record.sourceApp)
    }

    @Test
    fun jsonRoundTripKeepsEveryFieldIncludingTheResumeFlags() {
        val original = QueueRecord(
            key = "20260101T123000Z-a1b2c3d4",
            captureId = "a1b2c3d4",
            createdAt = now,
            text = "line one\nline \"two\" ✓",
            url = null,
            title = "Title",
            note = "because",
            sourceApp = "Browser",
            files = listOf(
                QueueFile("a.jpg", "image/jpeg", 10, 99, "/data/q/a", "ab".repeat(32), prepared = true, uploaded = true, shrinkNote = "1.0 MB → 0.5 MB"),
                QueueFile("b.pdf", "application/pdf", 5, 5, "/data/q/b"),
            ),
            status = Status.PENDING,
            attempts = 3,
            errorKind = FailureKind.SERVER,
            errorDetail = "HTTP 503",
            idChecked = true,
            manifestUploaded = false,
            readyUploaded = false,
            sentAt = 123L,
            processingFailed = true,
        )
        val decoded = QueueRecordJson.decode(QueueRecordJson.encode(original))
        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun corruptJsonDecodesToNullInsteadOfCrashing() {
        assertNull(QueueRecordJson.decode(""))
        assertNull(QueueRecordJson.decode("{"))
        assertNull(QueueRecordJson.decode("{\"key\":1}"))
    }

    @Test
    fun unknownEnumValuesFallBackSafely() {
        val json = QueueRecordJson.encode(capture("x")).replace("\"PENDING\"", "\"FROM_THE_FUTURE\"")
        assertEquals(Status.PENDING, QueueRecordJson.decode(json)?.status)
    }
}
