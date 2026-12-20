package com.ironcoreapps.snapvault.core

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonAndIdTest {

    @Test
    fun stringsAreEscapedAndParsedBack() {
        val tricky = "quote\" backslash\\ newline\n tab\t control\u0001 emoji 😀 turkish ğüşiöç"
        val encoded = Json.stringify(mapOf("s" to tricky))
        assertFalse(encoded.contains('\n'))
        assertEquals(mapOf("s" to tricky), Json.parse(encoded))
    }

    @Test
    fun structuresRoundTripAndKeepKeyOrder() {
        val value = linkedMapOf<String, Any?>("z" to 1, "a" to listOf(true, false, null, "x"), "m" to linkedMapOf("n" to 2L))
        val parsed = Json.parse(Json.stringify(value, indent = 2)) as Map<*, *>
        assertEquals(listOf("z", "a", "m"), parsed.keys.toList())
        assertEquals(1L, parsed["z"])
        assertEquals(listOf(true, false, null, "x"), parsed["a"])
    }

    @Test
    fun parserHandlesNumbersAndEscapes() {
        assertEquals(-12L, Json.parse("-12"))
        assertEquals(1.5, Json.parse("1.5"))
        assertEquals(1000.0, Json.parse("1e3"))
        assertEquals("é/", Json.parse("\"\\u00e9\\/\""))
        assertEquals(emptyList<Any?>(), Json.parse(" [ ] "))
        assertEquals(emptyMap<String, Any?>(), Json.parse("{}"))
    }

    @Test
    fun malformedInputIsRejected() {
        for (bad in listOf("", "{", "[1,]", "{\"a\"}", "tru", "\"abc", "1 2", "{\"a\":1,}", "'x'")) {
            try {
                Json.parse(bad)
                throw AssertionError("accepted: $bad")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun hexIdsAreEightLowercaseHexDigits() {
        repeat(200) { assertTrue(CaptureId.isValid(CaptureId.newHex())) }
        assertEquals("0000002a", CaptureId.newHex(object : Random() { override fun nextInt() = 42 }))
        assertEquals("ffffffff", CaptureId.newHex(object : Random() { override fun nextInt() = -1 }))
        assertFalse(CaptureId.isValid("ABCDEF12"))
        assertFalse(CaptureId.isValid("abc"))
        assertFalse(CaptureId.isValid("abcdef123"))
    }

    @Test
    fun timestampsUseUtcAndMatchToTheSecond() {
        val seconds = 1_767_270_600L
        assertEquals("20260101T123000Z", CaptureId.dirTimestamp(seconds))
        assertEquals("2026-01-01T12:30:00Z", CaptureId.isoTimestamp(seconds))
        assertEquals("20260101T123000Z-a1b2c3d4", CaptureId.dirName(seconds, "a1b2c3d4"))
        assertEquals("20260101T123059Z", CaptureId.dirTimestamp(seconds + 59))
    }
}
