package com.ironcoreapps.snapvault.core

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
import org.junit.Test

class GuardedReadTest {

    /** Delivers [first] bytes, then blocks until [release] (ignores close, like a hostile provider). */
    private class BlockingStream(private val first: Int, val release: CountDownLatch = CountDownLatch(1)) : InputStream() {
        var delivered = 0
        @Volatile var closed = false
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (delivered < first) {
                val n = minOf(len, first - delivered)
                delivered += n
                return n
            }
            release.await() // blocks; an interrupt would end it, close does not
            return -1
        }
        override fun close() { closed = true }
    }

    private fun tempTarget(): File = File.createTempFile("guarded", ".bin").also { it.delete() }

    @Test
    fun blockingStreamIsAbortedAfterStall_partialFileRemoved() {
        val stream = BlockingStream(first = 1000)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        val started = System.nanoTime()
        try {
            GuardedRead.run(stallMillis = 300, cancelled = { false }, abort = {
                held.get()?.close()
                target.delete()
            }) { progress ->
                GuardedRead.copyToFile({ stream }, target, AttachmentStream.ShareBudget(), IllegalStateException(), held, progress)
            }
            fail("expected Stalled")
        } catch (e: GuardedRead.Stalled) {
            // expected
        }
        val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertTrue("gave up too late: $elapsed ms", elapsed < 5_000)
        assertTrue(stream.closed)
        assertFalse("partial file must be gone", target.exists())
        stream.release.countDown() // let the abandoned worker finish
    }

    @Test
    fun cancellationReturnsPromptlyEvenIfReadIgnoresClose() {
        val stream = BlockingStream(first = 10)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        val cancel = AtomicBoolean(false)
        Thread { Thread.sleep(200); cancel.set(true) }.start()
        val started = System.nanoTime()
        try {
            GuardedRead.run(stallMillis = 60_000, cancelled = { cancel.get() }, abort = {
                held.get()?.close()
                target.delete()
            }) { progress ->
                GuardedRead.copyToFile({ stream }, target, AttachmentStream.ShareBudget(), IllegalStateException(), held, progress)
            }
            fail("expected cancellation")
        } catch (e: CancellationException) {
            // expected
        }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 5_000)
        assertFalse(target.exists())
        stream.release.countDown()
    }

    @Test
    fun lateWakingWorkerLeavesNoFile() {
        val stream = BlockingStream(first = 10)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        try {
            GuardedRead.run(stallMillis = 200, cancelled = { false }, abort = { target.delete() }) { progress ->
                GuardedRead.copyToFile({ stream }, target, AttachmentStream.ShareBudget(), IllegalStateException(), held, progress)
            }
            fail("expected Stalled")
        } catch (e: GuardedRead.Stalled) {
            // expected
        }
        stream.release.countDown() // the worker now reads EOF, then finds it was abandoned
        Thread.sleep(300)
        assertFalse(target.exists())
    }

    @Test
    fun healthyCopyCompletesAndSlowButSteadyProviderIsNotStalled() {
        val data = ByteArray(300_000) { it.toByte() }
        val slow = object : InputStream() {
            var pos = 0
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= data.size) return -1
                Thread.sleep(40) // each chunk is slower than the poll interval but well under the stall limit
                val n = minOf(len, 8192, data.size - pos)
                System.arraycopy(data, pos, b, off, n)
                pos += n
                return n
            }
        }
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        GuardedRead.run(stallMillis = 500, cancelled = { false }, abort = { target.delete() }) { progress ->
            GuardedRead.copyToFile({ slow }, target, AttachmentStream.ShareBudget(), IllegalStateException(), held, progress)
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
            GuardedRead.run(stallMillis = 1_000, cancelled = { false }, abort = {}) { progress ->
                GuardedRead.copyToFile({ boom }, target, AttachmentStream.ShareBudget(), IllegalStateException(), held, progress)
            }
            fail("expected IOException")
        } catch (e: java.io.IOException) {
            // expected
        }
        assertFalse(target.exists())
    }

    @Test
    fun blockedOpenIsGuardedToo() {
        val gate = CountDownLatch(1)
        val target = tempTarget()
        val held = AtomicReference<java.io.Closeable?>()
        try {
            GuardedRead.run(stallMillis = 200, cancelled = { false }, abort = { target.delete() }) { progress ->
                GuardedRead.copyToFile({ gate.await(); null }, target, AttachmentStream.ShareBudget(), IllegalStateException(), held, progress)
            }
            fail("expected Stalled")
        } catch (e: GuardedRead.Stalled) {
            // expected
        }
        gate.countDown()
    }
}
