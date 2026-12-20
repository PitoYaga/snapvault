package com.ironcoreapps.snapvault.core

import java.util.Locale

/**
 * Attachment file names that satisfy SPEC.md: no directory separators or control characters,
 * at most 255 UTF-8 bytes, unique ignoring case, and never one of the reserved names
 * `capture.json`, `READY`, `ERROR.md` (compared case-insensitively).
 */
object AttachmentNames {

    /** Kept well below the 255-byte limit so a numeric suffix still fits. */
    private const val MAX_NAME_BYTES = 200
    private const val MAX_EXTENSION_CHARS = 10
    private val RESERVED = setOf("capture.json", "ready", "error.md")
    private val UNSAFE = Regex("[^\\p{L}\\p{N}._-]")

    fun sanitize(raw: String): String {
        var name = raw.replace(UNSAFE, "_").trim('_', '.')
        if (name.isEmpty()) name = "file"
        if (name.lowercase(Locale.ROOT) in RESERVED) name = "_$name"
        return clamp(name)
    }

    /** Makes [names] unique ignoring case by inserting `-2`, `-3`, … before the extension. */
    fun uniqueAll(names: List<String>): List<String> {
        val taken = mutableSetOf<String>()
        return names.map { name ->
            val result = unique(name, taken)
            taken += result.lowercase(Locale.ROOT)
            result
        }
    }

    /** [taken] holds lower-cased (Locale.ROOT) names already in use. */
    fun unique(name: String, taken: Set<String>): String {
        if (name.lowercase(Locale.ROOT) !in taken) return name
        val (base, ext) = split(name)
        var counter = 2
        while (true) {
            val candidate = "$base-$counter$ext"
            if (candidate.lowercase(Locale.ROOT) !in taken) return candidate
            counter++
        }
    }

    fun utf8Length(text: String): Int = text.toByteArray(Charsets.UTF_8).size

    private fun split(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && name.length - dot <= MAX_EXTENSION_CHARS) {
            name.substring(0, dot) to name.substring(dot)
        } else {
            name to ""
        }
    }

    private fun clamp(name: String): String {
        if (utf8Length(name) <= MAX_NAME_BYTES) return name
        val (base, ext) = split(name)
        val budget = MAX_NAME_BYTES - utf8Length(ext)
        val out = StringBuilder()
        var used = 0
        var i = 0
        while (i < base.length) {
            val cp = base.codePointAt(i)
            val chars = Character.toChars(cp)
            val size = String(chars).toByteArray(Charsets.UTF_8).size
            if (used + size > budget) break
            out.append(chars)
            used += size
            i += chars.size
        }
        return out.toString().trim('_', '.').ifEmpty { "file" } + ext
    }
}
