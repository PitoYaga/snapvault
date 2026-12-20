package com.ironcoreapps.snapvault.data

import android.content.Context
import java.io.File

/**
 * Local queue: `filesDir/queue/<key>/record.json` plus the payload files.
 *
 * No Room: the queue is small and a JSON file per capture keeps the build simple. Writes go
 * through a temp file + rename so a process kill cannot leave a half-written record (resuming a
 * partial upload depends on the `uploaded` flags being intact). All calls are guarded by a lock;
 * call from an IO dispatcher.
 */
class QueueStore(context: Context) {

    private val root = File(context.filesDir, "queue")
    private val lock = Any()

    /** Persists the record and moves its payload files into the queue folder (cacheDir can be purged). */
    fun add(record: QueueRecord): QueueRecord = synchronized(lock) {
        val dir = File(root, record.key).apply { mkdirs() }
        val moved = record.files.map { f ->
            val source = File(f.path)
            val target = File(dir, source.name)
            if (source.absolutePath != target.absolutePath) {
                if (target.exists()) target.delete()
                if (!source.renameTo(target)) {
                    source.copyTo(target, overwrite = true)
                    source.delete()
                }
            }
            f.copy(path = target.absolutePath)
        }
        val stored = record.copy(files = moved)
        write(stored)
        stored
    }

    /** Overwrites an existing record; a record deleted meanwhile is not resurrected. */
    fun update(record: QueueRecord): Unit = synchronized(lock) {
        if (File(root, record.key).isDirectory) write(record)
    }

    fun get(key: String): QueueRecord? = synchronized(lock) { read(File(root, key)) }

    fun list(): List<QueueRecord> = synchronized(lock) {
        (root.listFiles() ?: emptyArray())
            .filter { it.isDirectory }
            .mapNotNull { read(it) }
            .sortedWith(compareByDescending<QueueRecord> { it.createdAt }.thenByDescending { it.key })
    }

    /** Pending work, oldest first. */
    fun pending(): List<QueueRecord> =
        list().filter { it.status == Status.PENDING || it.status == Status.SENDING }.reversed()

    fun delete(key: String): Unit = synchronized(lock) {
        File(root, key).deleteRecursively()
    }

    /** Claims the record for sending and counts the attempt. Null if it no longer exists. */
    fun markSending(key: String): QueueRecord? = modify(key) {
        it.copy(status = Status.SENDING, attempts = it.attempts + 1)
    }

    /** Transient failure: stays in the queue, the reason is shown, WorkManager retries. */
    fun markWaiting(key: String, kind: FailureKind, detail: String): QueueRecord? = modify(key) {
        it.copy(status = Status.PENDING, errorKind = kind, errorDetail = detail.take(MAX_DETAIL))
    }

    fun markError(key: String, kind: FailureKind, detail: String): QueueRecord? = modify(key) {
        it.copy(status = Status.ERROR, errorKind = kind, errorDetail = detail.take(MAX_DETAIL))
    }

    /** Everything is in the repository: payload files are deleted, the record stays as read-only history. */
    fun markSent(key: String): QueueRecord? = synchronized(lock) {
        val dir = File(root, key)
        val current = read(dir) ?: return null
        dir.listFiles()?.filter { it.name != RECORD_FILE }?.forEach { it.deleteRecursively() }
        val sent = current.copy(
            status = Status.SENT,
            errorKind = null,
            errorDetail = null,
            files = current.files.map { it.copy(path = "") },
            sentAt = System.currentTimeMillis() / 1000,
        )
        write(sent)
        sent
    }

    /** "Retry" for an errored record: starts over, keeping already uploaded files. */
    fun requeue(key: String): QueueRecord? = modify(key) {
        if (it.status != Status.ERROR) it else it.copy(status = Status.PENDING, attempts = 0, errorKind = null, errorDetail = null)
    }

    /** After a settings change, errors caused by token/repository get another chance. Returns the count. */
    fun requeueConfigErrors(): Int = synchronized(lock) {
        var count = 0
        for (record in list()) {
            if (record.status == Status.ERROR && record.errorKind?.configLevel == true) {
                write(record.copy(status = Status.PENDING, attempts = 0, errorKind = null, errorDetail = null))
                count++
            }
        }
        count
    }

    fun markProcessingFailed(key: String): QueueRecord? = modify(key) { it.copy(processingFailed = true) }

    private fun modify(key: String, change: (QueueRecord) -> QueueRecord): QueueRecord? = synchronized(lock) {
        val current = read(File(root, key)) ?: return null
        val changed = change(current)
        write(changed)
        changed
    }

    private fun write(record: QueueRecord) {
        val dir = File(root, record.key).apply { mkdirs() }
        val temp = File(dir, "$RECORD_FILE.tmp")
        temp.writeText(QueueRecordJson.encode(record), Charsets.UTF_8)
        val target = File(dir, RECORD_FILE)
        if (!temp.renameTo(target)) {
            target.delete()
            check(temp.renameTo(target)) { "could not write queue record" }
        }
    }

    private fun read(dir: File): QueueRecord? {
        val file = File(dir, RECORD_FILE)
        if (!file.isFile) return null
        return QueueRecordJson.decode(file.readText(Charsets.UTF_8))
    }

    private companion object {
        const val RECORD_FILE = "record.json"
        const val MAX_DETAIL = 300
    }
}
