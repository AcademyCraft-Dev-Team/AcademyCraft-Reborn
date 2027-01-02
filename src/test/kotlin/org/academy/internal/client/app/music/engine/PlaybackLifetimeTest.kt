package org.academy.internal.client.app.music.engine

import org.academy.internal.client.app.music.common.PlaybackState
import org.academy.internal.client.app.music.decoder.AudioStream
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ShortBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class PlaybackLifetimeTest {
    private class Source : PlaybackSource {
        override val bufferIds = intArrayOf(1, 2)
        override var processedBufferCount = 0
        override var queuedBufferCount = 0
        override val currentTimeOffset = 0f
        override var isPlaying = false
        var gain = 0f
        var closes = 0
        var failInit = false
        var failUpload = false
        var failControl = false
        override fun initialize() = check(!failInit)
        override fun destroy() {
            closes++
        }

        override fun play() {
            isPlaying = true
        }

        override fun pause() {
            isPlaying = false
        }

        override fun stop() {
            check(!failControl)
            isPlaying = false
            processedBufferCount = 0
            queuedBufferCount = 0
        }

        override fun queueBuffer(bufferId: Int, format: Int, data: ByteBuffer, sampleRate: Int) {
            check(!failUpload)
            check(data.remaining() == 48000)
            queuedBufferCount++
        }

        override fun unqueueSingleProcessedBuffer(): Int {
            processedBufferCount--
            return queuedBufferCount--
        }

        override fun getBufferSize(bufferId: Int) = 48000
        override fun setVolume(value: Float) {
            check(!failControl)
            gain = value
        }
    }

    private class Stream(val read: () -> Int) : AudioStream {
        override val sampleRate = 48000
        override val channels = 2
        override val totalSamples = 120000L
        var closes = 0
        private val closed = CountDownLatch(1)
        private lateinit var decoder: Thread
        val seeked = CountDownLatch(1)
        override fun read(pcmBuffer: ShortBuffer) = read()
        override fun seek(sampleFrame: Long) = seeked.countDown()
        override fun close() {
            closes++
            decoder = Thread.currentThread()
            closed.countDown()
        }

        fun awaitExit() {
            assertTrue(closed.await(5, TimeUnit.SECONDS))
            decoder.join(5000)
            assertFalse(decoder.isAlive)
        }
    }

    @Test
    fun initializationAndUploadFailuresCloseBothOwners() {
        for (initializing in listOf(true, false)) {
            val source = Source().apply { failInit = initializing; failUpload = !initializing }
            var reads = 0
            val stream = Stream { if (++reads <= 4) 12000 else 0 }
            assertThrows(IllegalStateException::class.java) {
                val state = AtomicReference(PlaybackState.PLAYING)
                val session = StreamingPlaybackSession.start(stream, source, state, 0.5f) { 0 }
                try {
                    stream.awaitExit()
                    session.update()
                } finally {
                    assertEquals(1, source.closes)
                    session.destroy()
                }
            }
            assertEquals(1, source.closes)
            assertEquals(1, stream.closes)
        }
    }

    @Test
    fun pausedSeekSkipsStaleFramesAndDrainsTail() {
        val source = Source()
        val state = AtomicReference(PlaybackState.PAUSED)
        val reading = CountDownLatch(1)
        val resume = CountDownLatch(1)
        var reads = 0
        val stream = Stream {
            if (++reads == 1) {
                reading.countDown()
                check(resume.await(5, TimeUnit.SECONDS))
            }
            if (reads <= 3) 12000 else 0
        }
        val session = StreamingPlaybackSession.start(stream, source, state, 0.5f) { 0 }
        try {
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            assertTrue(session.seek(12000))
            assertTrue(session.seek(48000))
            resume.countDown()
            assertTrue(stream.seeked.await(5, TimeUnit.SECONDS))
            stream.awaitExit()
            repeat(2) { session.update() }
            assertEquals(2, source.queuedBufferCount)
            assertEquals(1f, session.currentTime)
            assertFalse(source.isPlaying)
            assertEquals(0.5f, source.gain)
            session.setVolume(0.75f)
            state.set(PlaybackState.PLAYING)
            session.update()
            assertEquals(0.75f, source.gain)
            assertTrue(source.isPlaying)
            source.isPlaying = false
            source.processedBufferCount = 2
            session.update()
            assertTrue(session.isFinished)
            assertFalse(source.isPlaying)
            assertEquals(1.5f, session.currentTime)
        } finally {
            resume.countDown()
            session.destroy()
            session.destroy()
        }
        assertEquals(1, source.closes)
        assertEquals(1, stream.closes)
    }

    @Test
    fun failingSeekOrGainStopsProducerWithFullQueue() {
        for (seek in listOf(true, false)) {
            val source = Source()
            val full = CountDownLatch(1)
            var reads = 0
            val stream = Stream {
                if (++reads == 9) full.countDown()
                12000
            }
            val session =
                StreamingPlaybackSession.start(stream, source, AtomicReference(PlaybackState.PAUSED), 1f) { 0 }
            try {
                assertTrue(full.await(5, TimeUnit.SECONDS))
                source.failControl = true
                assertThrows(IllegalStateException::class.java) {
                    if (seek) session.seek(36000) else session.setVolume(0.25f)
                }
                stream.awaitExit()
                assertTrue(session.isFinished)
                assertFalse(session.seek(0))
            } finally {
                session.destroy()
            }
            assertEquals(1, source.closes)
            assertEquals(1, stream.closes)
        }
    }

    @Test
    fun timedOutDecoderKeepsStreamUntilItsReadReturns() {
        val source = Source()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val stream = Stream {
            entered.countDown()
            try {
                release.await()
            } catch (_: InterruptedException) {
                check(release.await(10, TimeUnit.SECONDS))
            }
            12000
        }
        val session = StreamingPlaybackSession.start(stream, source, AtomicReference(PlaybackState.PLAYING), 1f) { 0 }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            session.destroy()
            session.destroy()
            assertEquals(1, source.closes)
            assertEquals(0, stream.closes)
            assertFalse(session.seek(0))
        } finally {
            release.countDown()
            session.destroy()
        }
        stream.awaitExit()
        assertEquals(1, stream.closes)
        assertEquals(0, source.queuedBufferCount)
    }
}
