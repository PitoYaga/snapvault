package com.ironcoreapps.snapvault.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Small display helpers. Sizes are decimal (1 MB = 1,000,000 bytes), like the SPEC ceiling. */
object Format {

    fun size(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> String.format(Locale.getDefault(), "%.1f GB", bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000L -> "${bytes / 1_000} KB"
        else -> "$bytes B"
    }

    /** [epochMillis] in the user's locale and time zone, e.g. "20 Dec 23:41". */
    fun time(epochMillis: Long): String =
        DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.getDefault())
            .format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

    /** First non-empty line, cut at a word boundary after 60 characters. */
    fun titleFromText(text: String?): String? {
        val line = text?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        if (line.length <= 60) return line
        val cut = line.lastIndexOf(' ', 60).takeIf { it >= 20 } ?: 60
        return line.take(cut).trimEnd() + "…"
    }
}
