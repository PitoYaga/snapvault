package com.ironcoreapps.snapvault.core

import com.ironcoreapps.snapvault.data.FailureKind
import com.ironcoreapps.snapvault.data.QueueRecord
import java.io.File

/**
 * Publishes one capture to `inbox/<YYYYMMDDTHHMMSSZ>-<8hex>/` through the Contents API.
 *
 * Order (SPEC.md: never publish READY before all content is present):
 * 1. every attachment, in queue order
 * 2. `capture.json`
 * 3. the empty `READY` file, last
 *
 * Each successful PUT is persisted through [persist] **before** the next one starts, so after a
 * crash, a network drop or a backoff the next run continues at the first missing file instead of
 * starting over. The payload is never altered between attempts (SPEC: a retry reuses ID and payload).
 *
 * Pure Kotlin on top of [GitHubTransport]: unit-tested with a fake transport.
 */
class CaptureUploader(
    private val transport: GitHubTransport,
    private val config: RepoConfig,
    private val client: ClientInfo,
    private val newId: () -> String = { CaptureId.newHex() },
) {

    sealed interface Result {
        val record: QueueRecord

        /** Everything including READY is in the repository. */
        data class Done(override val record: QueueRecord) : Result

        /** Transient problem: try again later, progress so far is saved. */
        data class Retry(override val record: QueueRecord, val kind: FailureKind, val detail: String) : Result

        /** Permanent problem: needs the user (token, repository, file size, …). */
        data class Failed(override val record: QueueRecord, val kind: FailureKind, val detail: String) : Result
    }

    fun upload(start: QueueRecord, persist: (QueueRecord) -> Unit): Result {
        var rec = start
        fun save(next: QueueRecord) {
            rec = next
            persist(next)
        }
        fun stopOn(outcome: Outcome): Result? = when (outcome) {
            Outcome.Success -> null
            is Outcome.Retry -> Result.Retry(rec, outcome.kind, outcome.detail)
            is Outcome.Fatal -> Result.Failed(rec, outcome.kind, outcome.detail)
        }

        rec.files.firstOrNull { !it.prepared || it.sha256 == null }?.let {
            return Result.Failed(rec, FailureKind.PREPARE_FAILED, "attachment ${it.name} was not prepared")
        }

        // IDs are unique for the repository's lifetime, including after deletion: a completion record
        // in .snapvault/processed/ means the ID is taken. Only possible to change before the first PUT.
        if (!rec.idChecked) {
            if (!rec.anythingUploaded) {
                var regenerated = 0
                while (true) {
                    val reply = transport.getContents(config, "$PROCESSED_DIR/${rec.captureId}.json")
                    if (reply is Reply.Http && reply.code == 404) break
                    if (reply is Reply.Http && reply.code == 200) {
                        if (++regenerated > MAX_ID_REGENERATIONS) {
                            return Result.Failed(rec, FailureKind.REJECTED, "no unused capture id found")
                        }
                        save(rec.copy(captureId = newId()))
                        continue
                    }
                    stopOn(ErrorClassifier.classify(reply))?.let { return it }
                    break
                }
            }
            save(rec.copy(idChecked = true))
        }

        for ((index, file) in rec.files.withIndex().toList()) {
            if (file.uploaded) continue
            val local = File(file.path)
            if (!local.isFile) {
                return Result.Failed(rec, FailureKind.PREPARE_FAILED, "local file missing: ${file.name}")
            }
            stopOn(publish(rec, file.name, Payload.LocalFile(local)))?.let { return it }
            save(rec.copy(files = rec.files.mapIndexed { i, f -> if (i == index) f.copy(uploaded = true) else f }))
        }

        if (!rec.manifestUploaded) {
            val manifest = ManifestBuilder.build(rec, client).toByteArray(Charsets.UTF_8)
            stopOn(publish(rec, MANIFEST_NAME, Payload.Bytes(manifest)))?.let { return it }
            save(rec.copy(manifestUploaded = true))
        }

        if (!rec.readyUploaded) {
            stopOn(publish(rec, READY_NAME, Payload.Bytes(ByteArray(0))))?.let { return it }
            save(rec.copy(readyUploaded = true))
        }
        return Result.Done(rec)
    }

    private fun publish(rec: QueueRecord, name: String, payload: Payload): Outcome {
        val path = "$INBOX_DIR/${rec.dirName}/$name"
        val outcome = ErrorClassifier.classify(
            transport.putFile(config, path, payload, "snapvault: capture ${rec.captureId}"),
        )
        if (outcome is Outcome.Retry && outcome.kind == FailureKind.CONFLICT) {
            // 409/422 also means "already exists": an earlier attempt may have landed right before the
            // app was interrupted and could not record it. Same payload, so that counts as done.
            val existing = transport.getContents(config, path)
            if (existing is Reply.Http && existing.code == 200) return Outcome.Success
        }
        return outcome
    }

    companion object {
        const val INBOX_DIR = "inbox"
        const val PROCESSED_DIR = ".snapvault/processed"
        const val MANIFEST_NAME = "capture.json"
        const val READY_NAME = "READY"
        private const val MAX_ID_REGENERATIONS = 5
    }
}
