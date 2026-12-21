package com.ironcoreapps.snapvault.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Provider operations, including close, may block indefinitely. Both worker pools are bounded. */
object GuardedRead {
    class Stalled : IOException("provider read stalled")
    class Busy : IOException("provider workers busy")

    const val STALL_MILLIS = 30_000L
    internal const val MAX_WORKERS = 4
    private const val POLL_MILLIS = 50L

    internal fun pool(name: String) = ThreadPoolExecutor(
        0, MAX_WORKERS, 30, TimeUnit.SECONDS, SynchronousQueue(),
        { task -> Thread(task, name).apply { isDaemon = true } },
    )

    private val readers = pool("snapvault-provider-read")
    private val closers = pool("snapvault-provider-close")

    /** [abort] only deletes local files. Provider close is attempted on a separate bounded pool. */
    fun <T> run(
        stallMillis: Long,
        cancelled: () -> Boolean,
        abort: () -> Unit,
        held: AtomicReference<Closeable?> = AtomicReference(),
        readerPool: ThreadPoolExecutor = readers,
        closerPool: ThreadPoolExecutor = closers,
        body: (progress: () -> Unit) -> T,
    ): T {
        val lastProgress = AtomicLong(System.nanoTime())
        val gaveUp = AtomicBoolean(false)
        val task = FutureTask<T> {
            try {
                body {
                    if (gaveUp.get()) throw CancellationException("read abandoned")
                    lastProgress.set(System.nanoTime())
                }
            } finally {
                if (gaveUp.get()) abort()
            }
        }

        fun giveUp() {
            gaveUp.set(true)
            abort()
            try {
                closerPool.execute {
                    // Interrupting an interruptible channel may itself invoke blocking close code.
                    task.cancel(true)
                    runCatching { held.getAndSet(null)?.close() }
                }
            } catch (_: RejectedExecutionException) {
                task.cancel(false)
                // The reader still owns the stream and will close it if it wakes up.
            }
        }

        if (cancelled()) throw CancellationException("share replaced")
        try {
            readerPool.execute(task)
        } catch (_: RejectedExecutionException) {
            throw Busy()
        }
        try {
            while (true) {
                if (cancelled()) throw CancellationException("share replaced")
                if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - lastProgress.get()) > stallMillis) {
                    throw Stalled()
                }
                try {
                    val result = task.get(POLL_MILLIS, TimeUnit.MILLISECONDS)
                    if (cancelled()) throw CancellationException("share replaced")
                    return result
                } catch (_: TimeoutException) {
                    // Still running.
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
            }
        } catch (e: Throwable) {
            giveUp()
            throw e
        }
    }

    /** Publishes a stream for asynchronous close and closes even a late open result. */
    fun <T> withStream(
        open: () -> InputStream?,
        held: AtomicReference<Closeable?>,
        progress: () -> Unit,
        target: File,
        body: (InputStream) -> T,
    ): T {
        val input = open() ?: throw IllegalStateException("could not open stream")
        held.set(input)
        try {
            progress()
            return body(input)
        } catch (t: Throwable) {
            target.delete()
            throw t
        } finally {
            if (held.compareAndSet(input, null)) input.close()
        }
    }

    fun copyToFile(
        open: () -> InputStream?,
        target: File,
        maxBytes: Long,
        tooLarge: Exception,
        held: AtomicReference<Closeable?>,
        progress: () -> Unit,
    ) {
        try {
            withStream(open, held, progress, target) { input ->
                target.outputStream().use { output ->
                    AttachmentStream.copyLimited(input, output, maxBytes, tooLarge, progress)
                }
            }
        } catch (t: Throwable) {
            target.delete()
            throw t
        }
    }
}

/** Retains ownership until the IO result reaches its caller across the cancellable dispatch. */
internal suspend fun <T : Any> readOnIo(read: suspend () -> T, discard: (T) -> Unit): T {
    var pending: T? = null
    try {
        val result = withContext(Dispatchers.IO) { read().also { pending = it } }
        pending = null
        return result
    } finally {
        pending?.let { withContext(NonCancellable + Dispatchers.IO) { discard(it) } }
    }
}
