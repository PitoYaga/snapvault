package com.ironcoreapps.snapvault.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoConfigTest {

    @Test
    fun parsesOwnerSlashRepo() {
        assertEquals("octo" to "vault", RepoSpec.parse("octo/vault"))
        assertEquals("octo" to "vault", RepoSpec.parse("  octo/vault \n"))
        assertEquals("my-org" to "notes.v2_x", RepoSpec.parse("my-org/notes.v2_x"))
    }

    @Test
    fun acceptsPastedGitHubUrls() {
        assertEquals("octo" to "vault", RepoSpec.parse("https://github.com/octo/vault"))
        assertEquals("octo" to "vault", RepoSpec.parse("https://github.com/octo/vault/"))
        assertEquals("octo" to "vault", RepoSpec.parse("https://github.com/octo/vault.git"))
        assertEquals("octo" to "vault", RepoSpec.parse("github.com/octo/vault"))
    }

    @Test
    fun rejectsAnythingElse() {
        for (bad in listOf("", "octo", "octo/", "/vault", "a/b/c", "octo/va ult", "octo/../x", "octo/vault?x=1", "oc to/vault", "octo/..")) {
            assertNull("should reject '$bad'", RepoSpec.parse(bad))
        }
    }

    @Test
    fun branchNames() {
        assertTrue(RepoSpec.isValidBranch("main"))
        assertTrue(RepoSpec.isValidBranch("feature/inbox-2"))
        assertFalse(RepoSpec.isValidBranch(""))
        assertFalse(RepoSpec.isValidBranch("my branch"))
        assertFalse(RepoSpec.isValidBranch("/main"))
    }

    @Test
    fun theTokenNeverAppearsInToString() {
        val config = RepoConfig("octo", "vault", "main", "ghp_SUPERSECRET")
        assertFalse(config.toString().contains("ghp_SUPERSECRET"))
        assertTrue(config.toString().contains("octo"))
        assertFalse("string templates use toString too", "config=$config".contains("SUPERSECRET"))
    }
}
