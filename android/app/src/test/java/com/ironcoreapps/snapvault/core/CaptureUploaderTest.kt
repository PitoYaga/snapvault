package com.ironcoreapps.snapvault.core

import com.ironcoreapps.snapvault.data.FailureKind
import com.ironcoreapps.snapvault.data.QueueRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CaptureUploaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val transport = FakeTransport()

    /** Latest persisted state; the real app writes this to the queue file. */
    private lateinit var saved: QueueRecord
    private val persistCalls = mutableListOf<QueueRecord>()

    private fun uploader(newId: () -> String = { "00000001" }) = CaptureUploader(transport, TEST_CONFIG, TEST_CLIENT, newId)

    private fun run(record: QueueRecord, uploader: CaptureUploader = uploader()): CaptureUploader.Result {
        saved = record
        return uploader.upload(record) { saved = it; persistCalls += it }
    }

    private fun twoFiles() = preparedRecord(
        tmp.root,
        files = linkedMapOf("photo.jpg" to byteArrayOf(1, 2, 3), "paper.pdf" to byteArrayOf(4, 5)),
        text = "https://example.com/a",
        note = "because",
    )

    @Test
    fun attachmentsFirstThenManifestThenReadyLast() {
        val record = twoFiles()
        val result = run(record)

        assertTrue(result is CaptureUploader.Result.Done)
        val dir = "inbox/${record.dirName}"
        assertEquals("20260101T123000Z-a1b2c3d4", record.dirName)
        assertEquals(
            listOf("$dir/photo.jpg", "$dir/paper.pdf", "$dir/capture.json", "$dir/READY"),
            transport.committed,
        )
    }

    @Test
    fun readyIsEmptyAndEveryCommitUsesTheSpecMessage() {
        val record = twoFiles()
        run(record)
        assertEquals(0, transport.bytesOf("inbox/${record.dirName}/READY").size)
        assertTrue(transport.attempts.all { it.message == "snapvault: capture a1b2c3d4" })
    }

    @Test
    fun attachmentBytesAreUploadedUnchanged() {
        val record = twoFiles()
        run(record)
        assertEquals(listOf<Byte>(1, 2, 3), transport.bytesOf("inbox/${record.dirName}/photo.jpg").toList())
    }

    @Test
    fun uploadedManifestIsSchemaValidAndMatchesTheDirectory() {
        val record = twoFiles()
        run(record)
        val bytes = transport.bytesOf("inbox/${record.dirName}/capture.json")
        @Suppress("UNCHECKED_CAST")
        val manifest = Json.parse(String(bytes, Charsets.UTF_8)) as Map<String, Any?>
        assertEquals(emptyList<String>(), SchemaCheck.validate(manifest, record.dirName))
        assertEquals("url", manifest["kind"])
    }

    @Test
    fun finalRecordHasEverythingMarkedUploaded() {
        val result = run(twoFiles()) as CaptureUploader.Result.Done
        assertTrue(result.record.files.all { it.uploaded })
        assertTrue(result.record.manifestUploaded)
        assertTrue(result.record.readyUploaded)
        assertEquals(saved, result.record)
    }

    @Test
    fun readyIsNeverPublishedWhenTheManifestFails() {
        val record = twoFiles()
        transport.putHandler = { _, path -> if (path.endsWith("capture.json")) Reply.Http(503) else Reply.Http(201) }
        val result = run(record)

        assertTrue(result is CaptureUploader.Result.Retry)
        assertFalse(transport.committed.any { it.endsWith("/READY") })
        assertFalse(transport.attempts.any { it.path.endsWith("/READY") }) // not even attempted
    }

    @Test
    fun readyIsNeverPublishedWhenAnAttachmentFails() {
        transport.putHandler = { _, path -> if (path.endsWith("paper.pdf")) Reply.Http(500) else Reply.Http(201) }
        run(twoFiles())
        assertFalse(transport.attempts.any { it.path.endsWith("/READY") || it.path.endsWith("capture.json") })
    }

    @Test
    fun resumesAtTheFirstMissingFileAfterAPartialUpload() {
        val record = twoFiles()
        // First run: the second attachment fails with a server error.
        transport.putHandler = { _, path -> if (path.endsWith("paper.pdf")) Reply.Http(502) else Reply.Http(201) }
        val first = run(record)
        assertTrue(first is CaptureUploader.Result.Retry)
        assertEquals(listOf(true, false), saved.files.map { it.uploaded })

        // Second run starts from what was persisted and the server is healthy again.
        transport.putHandler = { _, _ -> Reply.Http(201) }
        val second = run(saved)
        assertTrue(second is CaptureUploader.Result.Done)

        val dir = "inbox/${record.dirName}"
        assertEquals(listOf("$dir/photo.jpg", "$dir/paper.pdf", "$dir/capture.json", "$dir/READY"), transport.committed)
        assertEquals("photo.jpg must be sent exactly once", 1, transport.attempts.count { it.path.endsWith("photo.jpg") })
    }

    @Test
    fun resumeAfterManifestUploadedOnlySendsReady() {
        val record = twoFiles()
        transport.putHandler = { _, path -> if (path.endsWith("/READY")) Reply.Http(503) else Reply.Http(201) }
        assertTrue(run(record) is CaptureUploader.Result.Retry)
        assertTrue(saved.manifestUploaded)
        assertFalse(saved.readyUploaded)

        transport.putHandler = { _, _ -> Reply.Http(201) }
        assertTrue(run(saved) is CaptureUploader.Result.Done)
        assertEquals(1, transport.attempts.count { it.path.endsWith("capture.json") })
        assertEquals(2, transport.attempts.count { it.path.endsWith("/READY") })
    }

    @Test
    fun aRetriedManifestIsByteIdentical() {
        val record = twoFiles()
        var manifestAttempts = 0
        transport.putHandler = { _, path ->
            if (path.endsWith("capture.json") && manifestAttempts++ == 0) Reply.Http(503) else Reply.Http(201)
        }
        run(record)
        run(saved)
        val manifests = transport.attempts.filter { it.path.endsWith("capture.json") }
        assertEquals(2, manifests.size)
        assertEquals(manifests[0].bytes.toList(), manifests[1].bytes.toList())
    }

    @Test
    fun anAttachmentThatLandedBeforeTheAppWasInterruptedCountsAsDone() {
        val record = twoFiles()
        val photo = "inbox/${record.dirName}/photo.jpg"
        transport.existing += photo // it is in the repository but our record does not know
        transport.putHandler = { _, path -> if (path == photo) Reply.Http(422, "{\"message\":\"Invalid request. \\\"sha\\\" wasn't supplied.\"}") else Reply.Http(201) }
        val result = run(record)
        assertTrue(result is CaptureUploader.Result.Done)
        assertTrue((result as CaptureUploader.Result.Done).record.files.all { it.uploaded })
    }

    @Test
    fun aConflictWithoutAnExistingFileIsRetried() {
        transport.putHandler = { _, _ -> Reply.Http(409, "{\"message\":\"is at abc but expected def\"}") }
        val result = run(twoFiles())
        assertTrue(result is CaptureUploader.Result.Retry)
        assertEquals(FailureKind.CONFLICT, (result as CaptureUploader.Result.Retry).kind)
        assertEquals(1, transport.attempts.size)
    }

    @Test
    fun aTakenIdIsReplacedBeforeTheFirstPut() {
        val record = twoFiles()
        transport.existing += ".snapvault/processed/a1b2c3d4.json"
        val result = run(record, uploader(newId = { "0badf00d" }))

        assertTrue(result is CaptureUploader.Result.Done)
        val done = (result as CaptureUploader.Result.Done).record
        assertEquals("0badf00d", done.captureId)
        assertEquals("20260101T123000Z-0badf00d", done.dirName)
        assertTrue(transport.committed.all { it.startsWith("inbox/20260101T123000Z-0badf00d/") })
        assertEquals(".snapvault/processed/0badf00d.json", transport.gets.last { it.startsWith(".snapvault") })
        assertEquals("snapvault: capture 0badf00d", transport.attempts.first().message)
        @Suppress("UNCHECKED_CAST")
        val manifest = Json.parse(String(transport.bytesOf("inbox/${done.dirName}/capture.json"))) as Map<String, Any?>
        assertEquals("0badf00d", manifest["id"])
        assertEquals(emptyList<String>(), SchemaCheck.validate(manifest, done.dirName))
    }

    @Test
    fun theIdIsNotChangedOnceUploadingStarted() {
        val record = twoFiles()
        transport.putHandler = { _, path -> if (path.endsWith("paper.pdf")) Reply.Http(503) else Reply.Http(201) }
        run(record)
        transport.existing += ".snapvault/processed/a1b2c3d4.json"
        transport.putHandler = { _, _ -> Reply.Http(201) }
        val second = run(saved, uploader(newId = { "0badf00d" })) as CaptureUploader.Result.Done
        assertEquals("a1b2c3d4", second.record.captureId)
    }

    @Test
    fun theIdCheckRunsOncePerCapture() {
        val record = twoFiles()
        transport.putHandler = { _, path -> if (path.endsWith("capture.json")) Reply.Http(503) else Reply.Http(201) }
        run(record)
        transport.putHandler = { _, _ -> Reply.Http(201) }
        run(saved)
        assertEquals(1, transport.gets.count { it.startsWith(".snapvault/processed/") })
    }

    @Test
    fun badTokenIsPermanentAndNothingElseIsSent() {
        transport.putHandler = { _, _ -> Reply.Http(401, "{\"message\":\"Bad credentials\"}") }
        val result = run(twoFiles())
        assertTrue(result is CaptureUploader.Result.Failed)
        assertEquals(FailureKind.BAD_TOKEN, (result as CaptureUploader.Result.Failed).kind)
        assertEquals(1, transport.attempts.size)
    }

    @Test
    fun networkErrorIsATransientRetryAndKeepsProgress() {
        transport.putHandler = { n, _ -> if (n == 1) Reply.NetworkError("timeout") else Reply.Http(201) }
        val result = run(twoFiles())
        assertTrue(result is CaptureUploader.Result.Retry)
        assertEquals(FailureKind.NETWORK, (result as CaptureUploader.Result.Retry).kind)
        assertEquals(listOf(true, false), saved.files.map { it.uploaded })
    }

    @Test
    fun anUnpreparedAttachmentIsNotUploaded() {
        val record = twoFiles()
        val broken = record.copy(files = record.files.map { it.copy(prepared = false) })
        val result = run(broken)
        assertTrue(result is CaptureUploader.Result.Failed)
        assertEquals(FailureKind.PREPARE_FAILED, (result as CaptureUploader.Result.Failed).kind)
        assertTrue(transport.attempts.isEmpty())
    }

    @Test
    fun aMissingLocalFileFailsInsteadOfPublishingAHalfCapture() {
        val record = twoFiles()
        java.io.File(record.files[1].path).delete()
        val result = run(record)
        assertTrue(result is CaptureUploader.Result.Failed)
        assertFalse(transport.attempts.any { it.path.endsWith("capture.json") || it.path.endsWith("/READY") })
    }

    @Test
    fun textOnlyCaptureNeedsNoAttachments() {
        val record = preparedRecord(tmp.root, text = "just a thought")
        val result = run(record)
        assertTrue(result is CaptureUploader.Result.Done)
        assertEquals(listOf("inbox/${record.dirName}/capture.json", "inbox/${record.dirName}/READY"), transport.committed)
    }

    @Test
    fun persistIsCalledAfterEverySuccessfulPutBeforeTheNextOne() {
        run(twoFiles())
        // id check + 2 files + manifest + READY = 5 persisted states.
        assertEquals(5, persistCalls.size)
        assertEquals(listOf(true, true), persistCalls[2].files.map { it.uploaded })
    }
}
