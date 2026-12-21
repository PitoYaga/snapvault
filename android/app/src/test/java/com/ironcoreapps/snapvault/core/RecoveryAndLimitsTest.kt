package com.ironcoreapps.snapvault.core

import androidx.work.NetworkType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecoveryAndLimitsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val requestBodies = mutableListOf<String>()

    /** The real transport with the network replaced by [reply]: method → (code, body). */
    private fun transport(reply: (String) -> Pair<Int, String>) = OkHttpGitHubTransport(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            request.body?.let { body -> requestBodies += Buffer().also { body.writeTo(it) }.readUtf8() }
            val (code, text) = reply(request.method)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(text.toResponseBody("application/json".toMediaType())).build()
        }.build(),
    )

    @Test
    fun aMatchingFileWithALargeContentsReplyIsAccepted() {
        val bytes = ByteArray(1_000_000) { it.toByte() }
        val content = java.util.Base64.getMimeEncoder().encodeToString(bytes)
        // `sha` and `size` come last on purpose: a cut-off body cannot be parsed at all.
        val body = Json.stringify(
            mapOf("content" to content, "sha" to Hashing.gitBlobSha1(bytes), "size" to bytes.size),
        )
        val file = tmp.newFile("big.bin").apply { writeBytes(bytes) }
        val reply = transport { 200 to body }.getContents(TEST_CONFIG, "inbox/x/big.bin") as Reply.Http
        assertEquals(body.length, reply.body.length)

        val record = preparedRecord(tmp.newFolder(), mapOf("big.bin" to file.readBytes()))
            .copy(idChecked = true, target = CaptureUploader.targetOf(TEST_CONFIG), manifestUploaded = true)
        val uploader = CaptureUploader(
            transport { method -> if (method == "PUT") 422 to "{}" else 200 to body },
            TEST_CONFIG,
            TEST_CLIENT,
        )
        var saved = record
        uploader.upload(record) { saved = it }
        assertTrue(saved.files.single().uploaded)
    }

    @Test
    fun aPutNeverSendsAShaSoItCanOnlyCreate() {
        transport { 201 to "{}" }.putFile(TEST_CONFIG, "inbox/x/READY", Payload.Bytes(ByteArray(0)), "m")
        @Suppress("UNCHECKED_CAST")
        val sent = Json.parse(requestBodies.single()) as Map<String, Any?>
        assertEquals(setOf("message", "branch", "content"), sent.keys)
    }

    @Test
    fun captureAttachmentCountIncludesExistingPickerAttachments() {
        assertTrue(AttachmentStream.fitsAttachmentCount(0, 100))
        assertFalse(AttachmentStream.fitsAttachmentCount(0, 101))
        assertTrue(AttachmentStream.fitsAttachmentCount(99, 1))
        assertFalse(AttachmentStream.fitsAttachmentCount(99, 2))
        assertFalse(AttachmentStream.fitsAttachmentCount(100, 1))
    }

    private class Over : RuntimeException()

    @Test
    fun theShareBudgetCoversAllFilesTogether() {
        val budget = AttachmentStream.ShareBudget(100)
        fun copy(n: Int) {
            val output = ByteArrayOutputStream()
            AttachmentStream.copyLimited(ByteArrayInputStream(ByteArray(n)), output, budget.remaining, Over())
            budget.consume(output.size().toLong())
        }
        copy(60)
        try {
            copy(41)
            fail("over the total")
        } catch (_: Over) {
        }
        copy(40) // the refused file did not use up the budget
        try {
            copy(1)
            fail("budget is used up")
        } catch (_: Over) {
        }
        assertEquals(200_000_000L, AttachmentStream.MAX_TOTAL_SHARE_BYTES)
    }

    @Test
    fun onlyCopiesFromAnEarlierProcessAreSwept() {
        val dir = tmp.newFolder("incoming")
        val start = System.currentTimeMillis()
        val old = File(dir, "old").apply { writeText("x"); setLastModified(start - 60_000) }
        val fresh = File(dir, "fresh").apply { writeText("x") }
        assertEquals(1, IncomingCopier.sweepOlderThan(dir, start - 2_000))
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun recoveryRunsEveryFifteenMinutesWithNetwork() {
        val spec = RecoveryWorker.request().workSpec
        assertEquals(15L * 60 * 1000, spec.intervalDuration)
        assertEquals(NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
    }

    @Test
    fun githubTokensAndCredentialHeadersAreRedacted() {
        val tail = "A1b2C3d4E5f6G7h8I9j0K1l2"
        for (token in listOf("ghp_$tail", "gho_$tail", "ghs_$tail", "github_pat_$tail")) {
            assertFalse(Redact.scrub("x $token y").contains(tail))
        }
        for (header in listOf(
            "Authorization: Basic dXNlcjpw",
            "{\"Authorization\":\"Bearer abc123\"}",
            "Cookie: session=s3cr3t; other=s3cr3t2",
            "Set-Cookie: id=s3cr3t; Path=/",
            "{\"cookie\": \"a=s3cr3t\"}",
        )) {
            val clean = Redact.scrub(header)
            for (secret in listOf("dXNlcjpw", "abc123", "s3cr3t")) assertFalse(clean, clean.contains(secret))
        }
        assertEquals("kept\n<redacted>\nkept", Redact.scrub("kept\nCookie: a=b\nkept"))
    }
}
