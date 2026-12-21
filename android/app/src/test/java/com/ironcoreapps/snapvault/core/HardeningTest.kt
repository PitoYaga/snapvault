package com.ironcoreapps.snapvault.core

import com.ironcoreapps.snapvault.data.QueueRecord
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HardeningTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // ---- git blob sha -----------------------------------------------------------------------

    @Test
    fun gitBlobShaMatchesGit() {
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", Hashing.gitBlobSha1(ByteArray(0)))
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", Hashing.gitBlobSha1("hello\n".toByteArray()))
        val file = tmp.newFile().apply { writeText("hello\n") }
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", Hashing.gitBlobSha1(file))
    }

    // ---- URI policy -------------------------------------------------------------------------

    @Test
    fun onlyContentUrisOfOtherAppsAreAccepted() {
        val own = "com.ironcoreapps.snapvault"
        assertTrue(UriPolicy.isAllowed("content", "media", own))
        assertTrue(UriPolicy.isAllowed("CONTENT", "com.android.providers.media.documents", own))
        assertFalse(UriPolicy.isAllowed("file", null, own))
        assertFalse(UriPolicy.isAllowed("file", "", own))
        assertFalse(UriPolicy.isAllowed(null, "media", own))
        assertFalse(UriPolicy.isAllowed("http", "example.com", own))
        assertFalse(UriPolicy.isAllowed("content", null, own))
        assertFalse(UriPolicy.isAllowed("content", own, own))
        assertFalse(UriPolicy.isAllowed("content", "$own.fileprovider", own))
        assertFalse(UriPolicy.isAllowed("content", "0@$own.fileprovider", own))
    }

    // ---- limited copy -----------------------------------------------------------------------

    private class Boom : RuntimeException()

    @Test
    fun copyStopsAtTheCeilingWhileStreaming() {
        val out = ByteArrayOutputStream()
        try {
            AttachmentStream.copyLimited(ByteArrayInputStream(ByteArray(100_000)), out, 10_000, Boom())
            fail("expected the ceiling to trigger")
        } catch (e: Boom) {
            assertTrue("nothing past the ceiling is written", out.size() <= 10_000 + 8192)
        }
    }

    @Test
    fun copyUnderTheCeilingIsComplete() {
        val data = ByteArray(5_000) { it.toByte() }
        val out = ByteArrayOutputStream()
        AttachmentStream.copyLimited(ByteArrayInputStream(data), out, 5_000, Boom())
        assertEquals(data.toList(), out.toByteArray().toList())
    }

    @Test
    fun copyCheckpointCanAbort() {
        try {
            AttachmentStream.copyLimited(ByteArrayInputStream(ByteArray(10)), ByteArrayOutputStream(), 100, Boom()) { throw Boom() }
            fail()
        } catch (_: Boom) {
        }
    }

    // ---- redaction --------------------------------------------------------------------------

    @Test
    fun tokensAndAuthorizationHeadersAreRemoved() {
        val classic = "ghp_" + "A1b2C3d4E5f6G7h8I9j0K1l2"
        val fine = "github_pat_" + "11ABCDEFG0abcdefghij_klmnopqrstuvwxyz"
        val text = "failed: Authorization: Bearer $classic; again $classic and $fine; token abcdefghijkl1234"
        val clean = Redact.scrub(text)
        assertFalse(clean.contains(classic))
        assertFalse(clean.contains(fine))
        assertFalse(clean.contains("abcdefghijkl1234"))
        assertTrue(clean.startsWith("failed:"))
    }

    @Test
    fun theExactSecretIsRemovedEvenWithoutAKnownShape() {
        assertEquals("x <redacted> y <redacted>", Redact.scrub("x s3cr3t-value y s3cr3t-value", "s3cr3t-value"))
        assertEquals("plain text", Redact.scrub("plain text", "", null))
    }

    @Test
    fun errorBodiesAndNetworkMessagesAreScrubbed() {
        val token = "ghp_" + "Z9y8X7w6V5u4T3s2R1q0P9o8"
        val http = ErrorClassifier.classify(Reply.Http(400, "{\"message\":\"bad Bearer $token\"}"))
        assertFalse((http as Outcome.Fatal).detail.contains(token))
        val net = ErrorClassifier.classify(Reply.NetworkError("unexpected $token end")) as Outcome.Retry
        assertFalse(net.detail.contains(token))
    }

    // ---- URL grammar (same as spec/capture.schema.json) -------------------------------------

    @Test
    fun aUrlNeedsAHost() {
        assertEquals("https://example.com/a?b=1#c", QueueRecord.extractUrl(" https://example.com/a?b=1#c "))
        assertEquals("http://localhost:8080", QueueRecord.extractUrl("http://localhost:8080"))
        assertEquals("https://[::1]/x", QueueRecord.extractUrl("https://[::1]/x"))
        assertEquals("https://user@example.com", QueueRecord.extractUrl("https://user@example.com"))
        for (bad in listOf("https:///", "https:///path", "http://", "https://?q=1", "https://#frag", "https://:80/", "https://@/x", "ftp://example.com", "https://exa mple.com", "see https://example.com")) {
            assertNull("must not be a URL: $bad", QueueRecord.extractUrl(bad))
        }
    }
}
