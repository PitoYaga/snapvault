package com.ironcoreapps.snapvault.core

/** Target repository and credentials for the GitHub Contents API. */
data class RepoConfig(
    val owner: String,
    val repo: String,
    val branch: String,
    val token: String,
) {
    /** The token must never end up in a log line or a crash report. */
    override fun toString(): String = "RepoConfig(owner=$owner, repo=$repo, branch=$branch, token=<redacted>)"
}

/** Parsing of the "owner/repo" settings field. */
object RepoSpec {

    private val NAME = Regex("^[A-Za-z0-9_.-]+$")
    private val URL_PREFIX = Regex("^(https?://)?(www\\.)?github\\.com/", RegexOption.IGNORE_CASE)

    /**
     * Accepts `owner/repo`, optionally written as a GitHub URL (`https://github.com/owner/repo`,
     * with or without `.git` or a trailing slash). Returns null when it is not a valid pair.
     */
    fun parse(input: String): Pair<String, String>? {
        val cleaned = input.trim().replace(URL_PREFIX, "").trimEnd('/').removeSuffix(".git")
        val parts = cleaned.split('/')
        if (parts.size != 2) return null
        val (owner, repo) = parts
        if (!NAME.matches(owner) || !NAME.matches(repo) || repo == "." || repo == "..") return null
        return owner to repo
    }

    /** Branch names are free-form in git; reject only what cannot be sent safely. */
    fun isValidBranch(branch: String): Boolean =
        branch.isNotBlank() && branch.none { it.isISOControl() || it == ' ' } && !branch.startsWith("/")
}
