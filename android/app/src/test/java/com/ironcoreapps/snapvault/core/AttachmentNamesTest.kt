package com.ironcoreapps.snapvault.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentNamesTest {

    @Test
    fun separatorsControlCharactersAndSpacesAreReplaced() {
        assertEquals("a_b_c.txt", AttachmentNames.sanitize("a/b\\c.txt"))
        assertEquals("a_b.txt", AttachmentNames.sanitize("a\u0000b.txt"))
        assertEquals("my_file.pdf", AttachmentNames.sanitize("my file.pdf"))
    }

    @Test
    fun unicodeLettersSurvive() {
        assertEquals("Çalışma-özeti.pdf", AttachmentNames.sanitize("Çalışma-özeti.pdf"))
    }

    @Test
    fun dotsOnlyAndEmptyNamesGetAFallback() {
        assertEquals("file", AttachmentNames.sanitize(""))
        assertEquals("file", AttachmentNames.sanitize("."))
        assertEquals("file", AttachmentNames.sanitize(".."))
        assertEquals("file", AttachmentNames.sanitize("///"))
    }

    @Test
    fun reservedNamesAreRenamedCaseInsensitively() {
        for (reserved in listOf("READY", "ready", "Ready", "capture.json", "CAPTURE.JSON", "ERROR.md", "error.MD")) {
            val result = AttachmentNames.sanitize(reserved)
            assertFalse("$reserved → $result", result.lowercase() in setOf("ready", "capture.json", "error.md"))
        }
    }

    @Test
    fun longNamesAreCutToFewerThan255BytesKeepingTheExtension() {
        val long = "ü".repeat(300) + ".jpg"
        val result = AttachmentNames.sanitize(long)
        assertTrue(AttachmentNames.utf8Length(result) <= 255)
        assertTrue(result.endsWith(".jpg"))
        val ascii = AttachmentNames.sanitize("x".repeat(400) + ".pdf")
        assertTrue(AttachmentNames.utf8Length(ascii) <= 255)
        assertTrue(ascii.endsWith(".pdf"))
    }

    @Test
    fun uniquenessIgnoresCaseAndKeepsTheExtension() {
        assertEquals(
            listOf("a.jpg", "A-2.JPG", "a-3.jpg", "b.jpg"),
            AttachmentNames.uniqueAll(listOf("a.jpg", "A.JPG", "a.jpg", "b.jpg")),
        )
    }

    @Test
    fun suffixingSkipsNamesAlreadyTaken() {
        assertEquals("a-3.jpg", AttachmentNames.unique("a.jpg", setOf("a.jpg", "a-2.jpg")))
        assertEquals("noext-2", AttachmentNames.unique("noext", setOf("noext")))
    }
}
