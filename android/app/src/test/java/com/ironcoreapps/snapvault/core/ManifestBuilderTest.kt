package com.ironcoreapps.snapvault.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ManifestBuilderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Suppress("UNCHECKED_CAST")
    private fun parse(json: String) = Json.parse(json) as Map<String, Any?>

    private fun assertValid(manifest: Map<String, Any?>, dirName: String? = null) {
        val errors = SchemaCheck.validate(manifest, dirName)
        assertTrue("schema violations: $errors", errors.isEmpty())
    }

    @Test
    fun urlCaptureMatchesSpecExample() {
        val record = preparedRecord(tmp.root, text = "https://example.com/article", note = "Read later", sourceApp = "Browser")
        val manifest = parse(ManifestBuilder.build(record, TEST_CLIENT))

        assertEquals(1L, manifest["schema_version"])
        assertEquals("a1b2c3d4", manifest["id"])
        assertEquals("2026-01-01T12:30:00Z", manifest["created_at"])
        assertEquals(mapOf("name" to "snapvault-android", "version" to "1.2.3", "platform" to "android"), manifest["client"])
        assertEquals("url", manifest["kind"])
        assertEquals("https://example.com/article", manifest["url"])
        assertEquals("Read later", manifest["note"])
        assertEquals("Browser", manifest["source_app"])
        assertEquals(emptyList<Any?>(), manifest["files"])
        assertFalse("a url capture must not repeat the url as text", "text" in manifest)
        assertValid(manifest, record.dirName)
    }

    @Test
    fun textCapture() {
        val record = preparedRecord(tmp.root, text = "Buy milk\nand \"quotes\" — ünïcode ✓")
        val manifest = parse(ManifestBuilder.build(record, TEST_CLIENT))
        assertEquals("text", manifest["kind"])
        assertEquals("Buy milk\nand \"quotes\" — ünïcode ✓", manifest["text"])
        assertFalse("url" in manifest)
        assertValid(manifest, record.dirName)
    }

    @Test
    fun fileCaptureCarriesNameMimeSizeAndSha256OfTheExactBytes() {
        val content = "hello pdf".toByteArray()
        val record = preparedRecord(tmp.root, files = mapOf("paper.pdf" to content))
        val manifest = parse(ManifestBuilder.build(record, TEST_CLIENT))
        assertEquals("file", manifest["kind"])
        @Suppress("UNCHECKED_CAST")
        val entry = (manifest["files"] as List<Map<String, Any?>>).single()
        assertEquals("paper.pdf", entry["name"])
        assertEquals("application/pdf", entry["mime"])
        assertEquals(content.size.toLong(), entry["size"])
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
        assertEquals(expected, entry["sha256"])
        assertValid(manifest, record.dirName)
    }

    @Test
    fun textWithAttachmentsKeepsBothAndStaysValid() {
        val record = preparedRecord(tmp.root, files = mapOf("a.jpg" to byteArrayOf(1, 2, 3)), text = "see photo")
        val manifest = parse(ManifestBuilder.build(record, TEST_CLIENT))
        assertEquals("text", manifest["kind"])
        assertValid(manifest, record.dirName)
    }

    @Test
    fun optionalFieldsAreOmittedWhenBlank() {
        val record = preparedRecord(tmp.root, text = "plain text", note = "  ", sourceApp = " ")
        val manifest = parse(ManifestBuilder.build(record, TEST_CLIENT))
        assertFalse("note" in manifest)
        assertFalse("source_app" in manifest)
    }

    @Test
    fun duplicateAndReservedAttachmentNamesAreMadeValid() {
        val record = preparedRecord(
            tmp.root,
            files = linkedMapOf(
                "photo.jpg" to byteArrayOf(1),
                "PHOTO.JPG" to byteArrayOf(2),
                "READY" to byteArrayOf(3),
                "capture.json" to byteArrayOf(4),
                "ERROR.md" to byteArrayOf(5),
                "../etc/passwd" to byteArrayOf(6),
            ),
        )
        val manifest = parse(ManifestBuilder.build(record, TEST_CLIENT))
        assertValid(manifest, record.dirName)
    }

    @Test
    fun outputIsDeterministicSoRetriesPublishIdenticalBytes() {
        val record = preparedRecord(tmp.root, files = mapOf("a.jpg" to byteArrayOf(9)), text = "x")
        assertEquals(ManifestBuilder.build(record, TEST_CLIENT), ManifestBuilder.build(record, TEST_CLIENT))
    }

    @Test(expected = IllegalStateException::class)
    fun unpreparedAttachmentIsRefused() {
        val record = preparedRecord(tmp.root, files = mapOf("a.jpg" to byteArrayOf(1)))
        ManifestBuilder.build(record.copy(files = record.files.map { it.copy(sha256 = null, prepared = false) }), TEST_CLIENT)
    }

    @Test
    fun theCheckerItselfRejectsInvalidManifests() {
        val good = parse(ManifestBuilder.build(preparedRecord(tmp.root, text = "t"), TEST_CLIENT))
        assertTrue(SchemaCheck.validate(good).isEmpty())
        assertTrue(SchemaCheck.validate(good + ("id" to "XYZ")).isNotEmpty())
        assertTrue(SchemaCheck.validate(good + ("created_at" to "2026-01-01 12:30:00")).isNotEmpty())
        assertTrue(SchemaCheck.validate(good + ("kind" to "file")).isNotEmpty()) // file kind without attachments
        assertTrue(SchemaCheck.validate(good + ("schema_version" to 2L)).isNotEmpty())
        assertTrue(SchemaCheck.validate(good, "20260101T123000Z-ffffffff").isNotEmpty()) // directory id differs
        assertTrue(SchemaCheck.validate(good, "20260101T123001Z-a1b2c3d4").isNotEmpty()) // directory timestamp differs
        assertTrue(SchemaCheck.validate(good + ("files" to listOf(mapOf("name" to "READY", "mime" to "x/y", "size" to 1L, "sha256" to "0".repeat(64))))).isNotEmpty())
    }
}
