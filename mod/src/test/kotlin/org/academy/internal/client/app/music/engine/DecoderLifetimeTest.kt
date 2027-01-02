package org.academy.internal.client.app.music.engine

import org.academy.internal.client.app.music.decoder.AudioStream
import org.academy.internal.client.app.music.decoder.DecoderThread
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.lwjgl.system.MemoryUtil
import java.nio.ByteBuffer
import java.nio.ShortBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class DecoderLifetimeTest {
    private class Stream(val readBlock: () -> Int) : AudioStream {
        override val channels = 2
        override val sampleRate = 48000
        override val totalSamples = 1200000L
        var closes = 0
        var failClose = false
        val seeks = mutableListOf<Long>()
        override fun read(pcmBuffer: ShortBuffer) = readBlock()
        override fun seek(sampleFrame: Long) {
            seeks.add(sampleFrame)
        }

        override fun close() {
            closes++
            check(!failClose)
        }
    }

    @Test
    fun stopAtFullQueueOrEndMarker() {
        for (end in listOf(false, true)) {
            val blocked = CountDownLatch(1)
            val queue = object : ArrayBlockingQueue<Any>(1) {
                override fun put(element: Any) {
                    if (remainingCapacity() == 0) blocked.countDown()
                    super.put(element)
                }
            }
            var reads = 0
            val stream = Stream { if (++reads == 2 && end) 0 else 12000 }
            val stop = AtomicBoolean()
            val thread = Thread(DecoderThread(stream, queue, stop, 0)).apply { isDaemon = true }
            thread.start()
            try {
                assertTrue(blocked.await(5, TimeUnit.SECONDS))
            } finally {
                stop.set(true)
                thread.interrupt()
                thread.join(3000)
                DecoderThread.drain(queue)
            }
            assertFalse(thread.isAlive)
            assertEquals(1, stream.closes)
            assertTrue(queue.isEmpty())
        }
    }

    @Test
    fun repeatedSeekDropsEarlierMarkerAndFrames() {
        val queue = ArrayBlockingQueue<Any>(8)
        lateinit var decoder: DecoderThread
        var reads = 0
        var last: DecoderThread.SeekComplete? = null
        val stream = Stream {
            if (++reads > 60) 0 else {
                if (reads % 6 == 0) last = decoder.seek(reads.toLong())
                12000
            }
        }
        decoder = DecoderThread(stream, queue, AtomicBoolean(), 0)
        decoder.run()
        assertEquals(10, stream.seeks.size)
        assertSame(last, queue.poll())
        assertSame(DecoderThread.PoisonPill, queue.poll())
        assertTrue(queue.isEmpty())
        assertNull(decoder.seek(5))
    }

    @Test
    fun closeAndUploadFailures() {
        val queue = ArrayBlockingQueue<Any>(8)
        var reads = 0
        val stream = Stream { if (++reads == 1) 12000 else 0 }.apply { failClose = true }
        val decoder = DecoderThread(stream, queue, AtomicBoolean(), 0)
        assertThrows(IllegalStateException::class.java) { decoder.run() }
        val block = queue.remove() as ByteBuffer
        assertEquals(48000, block.remaining())
        assertThrows(IllegalStateException::class.java) { BufferStreamer.consume(block) { error("upload") } }
        assertSame(DecoderThread.PoisonPill, queue.remove())
        assertFalse(BufferStreamer.consume(MemoryUtil.memAlloc(4)) { false })
        assertEquals(1, stream.closes)
    }
}
