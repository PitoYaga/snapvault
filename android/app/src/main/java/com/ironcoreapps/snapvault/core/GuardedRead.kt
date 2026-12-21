package com.ironcoreapps.snapvault.core

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Reads from a foreign content provider can block forever (a hung or malicious provider), and a
 * blocking `read()` cannot be interrupted by coroutine cancellation. The read therefore runs on its
 * own daemon thread while the caller only polls: it gives up on cancellation or when no progress was
 * made for [STALL_MILLIS], closes the stream and deletes the partial file. If the provider ignores
 * the close, only that one daemon thread stays stuck; the caller, the queue of shares and the
 * caller's coroutine scope are free.
 */
object GuardedRead {

    /** The provider delivered no data for too long. */
    class Stalled : IOException("provider read stalled")

    /** Longest allowed silence from the provider (opening the stream counts as well). */
    const val STALL_MILLIS = 30_000L

    private const val POLL_MILLIS = 50L

    /**
     * Runs [body] on a worker thread and waits for it. [body] must call `progress` regularly; it throws
     * [CancellationException] once this call has given up, so a late-waking worker stops by itself.
     * [abort] runs on the calling thread when giving up (close the stream, delete partial files).
     */
    fun <T> run(
        stallMillis: Long,
        cancelled: () -> Boolean,
        abort: () -> Unit,
        body: (progress: () -> Unit) -> T,
    ): T {
        val lastProgress = AtomicLong(System.nanoTime())
        val gaveUp = java.util.concurrent.atomic.AtomicBoolean(false)
        val task = FutureTask<T> {
            body {
                if (gaveUp.get()) throw CancellationException("read abandoned")
                lastProgress.set(System.nanoTime())
            }
        }
        Thread(task, "snapvault-provider-read").apply { isDaemon = true }.start()

        fun giveUp(): Unit {
            gaveUp.set(true)
            runCatching { abort() }
            task.cancel(true)
        }
        while (true) {
            try {
                return task.get(POLL_MILLIS, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                // still running: check the limits below
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            } catch (e: InterruptedException) {
                giveUp()
                throw e
            }
            if (cancelled()) {
                giveUp()
                throw CancellationException("share replaced")
            }
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - lastProgress.get()) > stallMillis) {
                giveUp()
                throw Stalled()
            }
        }
    }

    /** Reports progress before every read, so the guard sees that the stream is alive. */
    class ProgressInputStream(input: InputStream, private val progress: () -> Unit) : java.io.FilterInputStream(input) {
        override fun read(): Int {
            progress()
            return super.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            progress()
            return super.read(b, off, len)
        }
    }

    /**
     * Copies the stream returned by [open] into [target] within [budget]. The open stream is published
     * in [held] so that [run]'s abort can close it. A failed copy leaves no file behind.
     */
    fun copyToFile(
        open: () -> InputStream?,
        target: File,
        budget: AttachmentStream.ShareBudget,
        tooLarge: Exception,
        held: AtomicReference<Closeable?>,
        progress: () -> Unit,
    ) {
        try {
            val input = open() ?: throw IllegalStateException("could not open stream")
            held.set(input)
            progress()
            input.use {
                target.outputStream().use { output ->
                    budget.copy(input, output, tooLarge) { progress() }
                }
            }
        } catch (t: Throwable) {
            target.delete() // never leave a partial copy behind
            throw t
        }
    }
}
