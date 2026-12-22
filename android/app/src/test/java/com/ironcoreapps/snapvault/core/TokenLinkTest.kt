package com.ironcoreapps.snapvault.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenLinkTest {

    private val base = "https://github.com/settings/personal-access-tokens/new?"

    @Test
    fun emptyRepositoryHasNoTarget() {
        val url = TokenLink.url("")
        assertTrue(url.startsWith(base))
        assertFalse(url.contains("target_name"))
        assertTrue(url.contains("contents=write"))
        assertTrue(url.contains("expires_in=90"))
        assertTrue(url.contains("name=snapvault&"))
    }

    @Test
    fun validRepositoryAddsOwner() {
        assertTrue(TokenLink.url("octo/notes").endsWith("&target_name=octo"))
        assertTrue(TokenLink.url("https://github.com/octo/notes.git").endsWith("&target_name=octo"))
        assertEquals("octo/notes", TokenLink.repoLabel(" octo/notes "))
    }

    @Test
    fun invalidRepositoryHasNoTarget() {
        for (bad in listOf("octo", "a/b/c", "oc to/notes", "octo/..", "/")) {
            assertFalse(bad, TokenLink.url(bad).contains("target_name"))
            assertNull(bad, TokenLink.repoLabel(bad))
        }
    }

    @Test
    fun valuesAreUrlEncodedAndNameIsShort() {
        val url = TokenLink.url("octo/notes")
        assertFalse(url.contains(' '))
        assertTrue(url.contains("description=snapvault%20phone%20uploads%20%28Contents%3A%20Read%20and%20write%29"))
        assertTrue(TokenLink.TOKEN_NAME.length <= 40)
        // Only the query separators may be raw.
        assertEquals(4, url.count { it == '&' })
    }
}
