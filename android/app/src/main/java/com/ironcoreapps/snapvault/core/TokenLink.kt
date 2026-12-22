package com.ironcoreapps.snapvault.core

import java.net.URLEncoder

/** Builds the GitHub page link that pre-fills a new fine-grained token. Never carries a token. */
object TokenLink {

    private const val BASE = "https://github.com/settings/personal-access-tokens/new"
    const val TOKEN_NAME = "snapvault"
    private const val DESCRIPTION = "snapvault phone uploads (Contents: Read and write)"
    private const val EXPIRES_IN_DAYS = 90

    /**
     * [repository] is the raw settings field. When it is a valid owner/repo, the owner is
     * pre-selected as the resource owner. The repository itself cannot be chosen by URL.
     */
    fun url(repository: String): String {
        val params = mutableListOf(
            "name" to TOKEN_NAME,
            "description" to DESCRIPTION,
            "contents" to "write",
            "expires_in" to EXPIRES_IN_DAYS.toString(),
        )
        RepoSpec.parse(repository)?.let { (owner, _) -> params += "target_name" to owner }
        return BASE + "?" + params.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
    }

    /** The "owner/repo" text for the instructions, or null when the field is not a valid pair. */
    fun repoLabel(repository: String): String? = RepoSpec.parse(repository)?.let { "${it.first}/${it.second}" }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
