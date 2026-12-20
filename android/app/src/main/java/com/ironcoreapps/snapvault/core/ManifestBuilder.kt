package com.ironcoreapps.snapvault.core

import com.ironcoreapps.snapvault.data.QueueRecord

/** Identifies this client in `capture.json` (`client` object; all three fields nonempty). */
data class ClientInfo(val name: String, val version: String, val platform: String = "android")

/**
 * Builds `capture.json` exactly as SPEC.md / spec/capture.schema.json describe it.
 *
 * Deterministic: the same record always yields the same bytes, so a retried upload republishes
 * an identical payload.
 */
object ManifestBuilder {

    const val SCHEMA_VERSION = 1

    fun build(record: QueueRecord, client: ClientInfo): String {
        val manifest = LinkedHashMap<String, Any?>()
        manifest["schema_version"] = SCHEMA_VERSION
        manifest["id"] = record.captureId
        manifest["created_at"] = CaptureId.isoTimestamp(record.createdAt)
        manifest["client"] = linkedMapOf(
            "name" to client.name,
            "version" to client.version,
            "platform" to client.platform,
        )
        manifest["kind"] = record.kind
        when (record.kind) {
            "url" -> manifest["url"] = record.url
            "text" -> manifest["text"] = record.text
        }
        if (record.note.isNotBlank()) manifest["note"] = record.note
        record.sourceApp?.takeIf { it.isNotBlank() }?.let { manifest["source_app"] = it }
        manifest["files"] = record.files.map { f ->
            val sha = checkNotNull(f.sha256) { "attachment ${f.name} has no sha256 (not prepared)" }
            linkedMapOf<String, Any?>(
                "name" to f.name,
                "mime" to f.mime,
                "size" to f.size,
                "sha256" to sha,
            )
        }
        return Json.stringify(manifest, indent = 2) + "\n"
    }
}
