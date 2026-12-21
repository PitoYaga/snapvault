package com.ironcoreapps.snapvault.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogPrivacyTest {

    @Test
    fun errorKindIsTheClassNameOnly() {
        val e = java.io.IOException("content://com.evil.provider/secret/holiday.jpg: open failed")
        assertEquals("IOException", errorKind(e))
        assertFalse(errorKind(e).contains("content://"))
        assertEquals("unknown", errorKind(null))
        assertEquals("Stalled", errorKind(GuardedRead.Stalled()))
    }

    private fun mainSources(): List<File> {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        return root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    /** Every `Log.x(...)` call, joined over continuation lines up to its closing parenthesis. */
    private fun logCalls(text: String): List<String> {
        val calls = ArrayList<String>()
        var from = 0
        val start = Regex("""\bLog\.[vdiwe]\(""")
        while (true) {
            val m = start.find(text, from) ?: break
            var depth = 0
            var i = m.range.last
            while (i < text.length) {
                if (text[i] == '(') depth++
                if (text[i] == ')' && --depth == 0) break
                i++
            }
            calls += text.substring(m.range.first, minOf(i + 1, text.length))
            from = m.range.last + 1
        }
        return calls
    }

    @Test
    fun noLogCallCarriesUrisNamesMessagesOrThrowables() {
        val forbidden = listOf(
            Regex("""\buri\b""", RegexOption.IGNORE_CASE),
            Regex("""\.name\b"""),
            Regex("""\bintent\b|\bextras\b|\bkeySet\s*\(""", RegexOption.IGNORE_CASE),
            Regex("""\.message\b"""),
            Regex("""\.lastPathSegment\b"""),
            Regex("""\.path\b|\.absolutePath\b"""),
            Regex("""\bit\s*\)\s*$"""), // a throwable passed as last argument prints message + stack
            Regex(""",\s*(e|it|t|error|throwable|result\.exceptionOrNull\(\))\s*\)\s*$"""),
        )
        var checked = 0
        for (file in mainSources()) {
            for (call in logCalls(file.readText())) {
                checked++
                for (rule in forbidden) {
                    assertFalse("${file.name}: ${call.take(120)} matches ${rule.pattern}", rule.containsMatchIn(call))
                }
            }
        }
        assertTrue("expected to find log calls, found $checked", checked > 5)
    }
}
