package com.ironcoreapps.snapvault.core

/** Strips credentials from text before it is stored in the queue or shown to the user. */
object Redact {

    private const val MASK = "<redacted>"
    private val PATTERNS = listOf(
        Regex("(?i)authorization\\s*[:=]\\s*\\S+(\\s+[A-Za-z0-9._~+/=-]{8,})?"),
        Regex("(?i)\\b(bearer|token|basic)\\s+[A-Za-z0-9._~+/=-]{8,}"),
        Regex("\\bgh[pousr]_[A-Za-z0-9]{16,}"),
        Regex("\\bgithub_pat_[A-Za-z0-9_]{16,}"),
    )

    /** [secrets]: exact values (e.g. the configured token) removed wherever they appear. */
    fun scrub(text: String, vararg secrets: String?): String {
        var out = text
        for (secret in secrets) if (!secret.isNullOrBlank()) out = out.replace(secret, MASK)
        for (pattern in PATTERNS) out = pattern.replace(out, MASK)
        return out
    }
}
