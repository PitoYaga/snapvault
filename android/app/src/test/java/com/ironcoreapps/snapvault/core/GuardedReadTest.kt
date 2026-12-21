package com.ironcoreapps.snapvault.core

import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.After
import org.junit.Test

private fun awaitIgnoringInterrupt(gate: CountDownLatch) {
    while (true) {
        try {
            gate.await()
            return
        } catch (_: InterruptedException) {
            // A hostile provider may ignore interruption.
        }
    }
}

class GuardedReadTest {
    private val readers = GuardedRead.pool("test-reader")
    private val closers = GuardedRead.pool("test-closer")

    @After
    fun stopPools() {
        readers.shutdownNow()
        closers.shutdownNow()
    }

    private fun <T> runGuarded(
        stallMillis: Long,
        cancelled: () -> Boolean,
        abort: () -> Unit,
        held: AtomicReference<java.io.Closeable?> = AtomicReference(),
        body: (() -> Unit) -> T,
    ): T = GuardedRead.run(stallMillis, cancelled, abort, held, readers, closers, body)

    /** Delivers [first] bytes, then blocks until [release] (ignores close, like a hostile provider). */
    private class BlockingStream(private val first: Int, val release: CountDownLatch = CountDownLatch(1)) : InputStream() {
        var delivered = 0
        val closed = CountDownLatch(1)
        val blocked = CountDownLatch(1)
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (delivered < first) {
                val n = minOf(len, first - delivered)
                delivered += n
                return n
            }
            blocked.countDown()
            awaitIgnoringInterrupt(release)
            return -1
        }
        override fun close() { closed.countDown() }
    }

    private fun tempTarget(): File = File.createTempFile("guarded", ".bin").also { it.delete() }

    @Test
    fun blockingStreamIsAbortedAfterStall_partialFileRemoved() {
        val stream = BlockingStream(first = 1000)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        val started = System.nanoTime()
        try {
            runGuarded(stallMillis = 300, cancelled = { false }, held = held, abort = { target.delete() }) { progress ->
                GuardedRead.copyToFile({ stream }, target, AttachmentStream.MAX_TOTAL_SHARE_BYTES, IllegalStateException(), held, progress)
            }
            fail("expected Stalled")
        } catch (e: GuardedRead.Stalled) {
            // expected
        }
        try {
            assertTrue(stream.blocked.count == 0L)
            val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue("gave up too late: $elapsed ms", elapsed < 5_000)
            assertTrue(stream.closed.await(3, TimeUnit.SECONDS))
            assertFalse("partial file must be gone", target.exists())
        } finally {
            stream.release.countDown()
        }
    }

    @Test
    fun cancellationReturnsPromptlyEvenIfReadIgnoresClose() {
        val stream = BlockingStream(first = 10)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        val started = System.nanoTime()
        try {
            runGuarded(stallMillis = 60_000, cancelled = { stream.blocked.count == 0L }, held = held, abort = { target.delete() }) { progress ->
                GuardedRead.copyToFile({ stream }, target, AttachmentStream.MAX_TOTAL_SHARE_BYTES, IllegalStateException(), held, progress)
            }
            fail("expected cancellation")
        } catch (e: CancellationException) {
            // expected
        }
        try {
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 5_000)
            assertFalse(target.exists())
        } finally {
            stream.release.countDown()
        }
    }

    @Test
    fun lateWakingWorkerLeavesNoFile() {
        val stream = BlockingStream(first = 10)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        try {
            runGuarded(stallMillis = 200, cancelled = { false }, abort = { target.delete() }) { progress ->
                GuardedRead.copyToFile({ stream }, target, AttachmentStream.MAX_TOTAL_SHARE_BYTES, IllegalStateException(), held, progress)
            }
            fail("expected Stalled")
        } catch (e: GuardedRead.Stalled) {
            // expected
        }
        stream.release.countDown() // the worker now reads EOF, then finds it was abandoned
        readers.shutdown()
        assertTrue(readers.awaitTermination(3, TimeUnit.SECONDS))
        assertFalse(target.exists())
    }

    @Test
    fun lateReadCannotWriteOrSpendBudget() {
        val gate = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val output = java.io.ByteArrayOutputStream()
        val budget = AttachmentStream.ShareBudget(100)
        val remaining = budget.remaining
        val stream = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                awaitIgnoringInterrupt(gate)
                return 1
            }
        }
        try {
            val bytes = runGuarded(200, { false }, {}) { progress ->
                try {
                    AttachmentStream.copyLimited(stream, output, remaining, IllegalStateException(), progress)
                    output.size().toLong()
                } finally {
                    finished.countDown()
                }
            }
            budget.consume(bytes)
            fail("expected Stalled")
        } catch (_: GuardedRead.Stalled) {
        } finally {
            gate.countDown()
        }
        assertTrue(finished.await(2, TimeUnit.SECONDS))
        assertEquals(0, output.size())
        assertEquals(100L, budget.remaining)
    }

    @Test
    fun healthyCopyCompletesAndSlowButSteadyProviderIsNotStalled() {
        val data = ByteArray(300_000) { it.toByte() }
        val slow = object : InputStream() {
            var pos = 0
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= data.size) return -1
                Thread.sleep(40) // simulate a slow provider chunk, well below the stall limit
                val n = minOf(len, 8192, data.size - pos)
                System.arraycopy(data, pos, b, off, n)
                pos += n
                return n
            }
        }
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        runGuarded(stallMillis = 500, cancelled = { false }, abort = { target.delete() }) { progress ->
            GuardedRead.copyToFile({ slow }, target, AttachmentStream.MAX_TOTAL_SHARE_BYTES, IllegalStateException(), held, progress)
        }
        assertEquals(data.size.toLong(), target.length())
        target.delete()
    }

    @Test
    fun providerErrorPropagatesAndDeletesPartialFile() {
        val boom = object : InputStream() {
            override fun read(): Int = throw java.io.IOException("content://secret/provider/path.jpg exploded")
            override fun read(b: ByteArray, off: Int, len: Int): Int = read()
        }
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        try {
            runGuarded(stallMillis = 1_000, cancelled = { false }, abort = {}) { progress ->
                GuardedRead.copyToFile({ boom }, target, AttachmentStream.MAX_TOTAL_SHARE_BYTES, IllegalStateException(), held, progress)
            }
            fail("expected IOException")
        } catch (e: java.io.IOException) {
            // expected
        }
        assertFalse(target.exists())
    }

    @Test
    fun lateOpenClosesStream() {
        val gate = CountDownLatch(1)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        val stream = BlockingStream(0)
        try {
            runGuarded(stallMillis = 200, cancelled = { false }, held = held, abort = { target.delete() }) { progress ->
                GuardedRead.copyToFile({ awaitIgnoringInterrupt(gate); stream }, target,
                    AttachmentStream.MAX_TOTAL_SHARE_BYTES, IllegalStateException(), held, progress)
            }
            fail("expected Stalled")
        } catch (_: GuardedRead.Stalled) {
        } finally {
            gate.countDown()
        }
        assertTrue(stream.closed.await(3, TimeUnit.SECONDS))
        assertFalse(target.exists())
    }

    @Test
    fun blockedCloseAndReadDoNotDelayTimeout() {
        val readGate = CountDownLatch(1)
        val closeGate = CountDownLatch(1)
        val closeStarted = CountDownLatch(1)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        val stream = object : InputStream() {
            override fun read(): Int {
                awaitIgnoringInterrupt(readGate)
                return 1
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int = read()
            override fun close() {
                closeStarted.countDown()
                awaitIgnoringInterrupt(closeGate)
            }
        }
        val started = System.nanoTime()
        try {
            try {
                runGuarded(200, { false }, { target.delete() }, held) { progress ->
                    GuardedRead.copyToFile({ stream }, target, 100, IllegalStateException(), held, progress)
                }
                fail("expected Stalled")
            } catch (_: GuardedRead.Stalled) {
            }
            assertTrue(closeStarted.await(2, TimeUnit.SECONDS))
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 3000)
            assertFalse(target.exists())
        } finally {
            readGate.countDown()
            closeGate.countDown()
        }
    }

    @Test
    fun completedResultIsDiscardedWhenCancellationWins() {
        val target = tempTarget()
        val completed = AtomicBoolean(false)
        try {
            runGuarded(1000, { completed.get() }, { target.delete() }) {
                target.writeText("complete")
                completed.set(true)
                target
            }
            fail("expected cancellation")
        } catch (_: CancellationException) {
        }
        assertTrue(completed.get())
        assertFalse(target.exists())
    }

    @Test
    fun coroutineCancellationDiscardsSuccessfulIoResult() = runBlocking {
        val target = tempTarget()
        val produced = AtomicBoolean(false)
        val handedOver = AtomicBoolean(false)
        val job = launch {
            readOnIo(
                read = {
                    target.writeText("complete")
                    produced.set(true)
                    currentCoroutineContext().cancel()
                    target
                },
                discard = { it.delete() },
            )
            handedOver.set(true)
        }
        job.join()
        assertTrue(produced.get())
        assertFalse(handedOver.get())
        assertFalse(target.exists())
    }

    @Test
    fun saturatedWorkersRejectImmediately() {
        val gate = CountDownLatch(1)
        try {
            repeat(GuardedRead.MAX_WORKERS) {
                val entered = CountDownLatch(1)
                try {
                    runGuarded(200, { false }, {}) {
                        entered.countDown()
                        awaitIgnoringInterrupt(gate)
                    }
                    fail("expected Stalled")
                } catch (_: GuardedRead.Stalled) {
                }
                assertTrue(entered.count == 0L)
            }
            val started = System.nanoTime()
            try {
                runGuarded(30_000, { false }, {}) { fail("worker ran") }
                fail("expected Busy")
            } catch (_: GuardedRead.Busy) {
            }
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 500)
        } finally {
            gate.countDown()
        }
    }
}
