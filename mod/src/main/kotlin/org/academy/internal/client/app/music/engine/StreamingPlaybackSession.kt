package org.academy.internal.client.app.music.engine

import org.academy.internal.client.app.music.common.PlaybackState
import org.academy.internal.client.app.music.decoder.AudioStream
import org.academy.internal.client.app.music.decoder.DecoderFactory
import org.academy.internal.client.app.music.decoder.DecoderThread
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.BlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

class StreamingPlaybackSession private constructor(
    private val alPlayer: PlaybackSource,
    private val decoderRunnable: DecoderThread,
    private val decoderThread: Thread,
    private val decodedDataQueue: BlockingQueue<Any>,
    private val bufferStreamer: BufferStreamer,
    val sampleRate: Int,
    val totalSamples: Long,
    private val desiredState: AtomicReference<PlaybackState>,
    private val shutdownDecoder: AtomicBoolean
) {
    val currentTime: Float
        @Synchronized get() = if (shutdownDecoder.get()) 0f else bufferStreamer.getCurrentTime(
            sampleRate
        )
    val totalDuration: Float get() = if (sampleRate > 0) totalSamples.toFloat() / sampleRate else 0f
    val isFinished: Boolean @Synchronized get() = shutdownDecoder.get() || bufferStreamer.isFinished

    @Synchronized
    fun seek(frame: Long): Boolean {
        val request = decoderRunnable.seek(frame) ?: return false
        withSource { bufferStreamer.seek(request) }
        return true
    }

    @Synchronized
    fun destroy() {
        if (!shutdownDecoder.compareAndSet(false, true)) return
        decoderThread.interrupt()
        try {
            decoderThread.join(1000)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            try {
                DecoderThread.drain(decodedDataQueue)
            } finally {
                alPlayer.destroy()
            }
        }
    }

    @Synchronized
    fun update() {
        if (shutdownDecoder.get()) return
        withSource {
            bufferStreamer.update()
            when (desiredState.get()) {
                PlaybackState.PLAYING -> if (bufferStreamer.isPrimed && !bufferStreamer.isFinished && !alPlayer.isPlaying) alPlayer.play()
                PlaybackState.PAUSED, PlaybackState.IDLE -> if (alPlayer.isPlaying) alPlayer.pause()
            }
        }
    }

    private inline fun withSource(operation: () -> Unit) {
        try {
            operation()
        } catch (failure: Throwable) {
            runCatching { destroy() }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
    }

    @Synchronized
    fun setVolume(value: Float) {
        if (!shutdownDecoder.get()) withSource { alPlayer.setVolume(value) }
    }

    companion object {
        private const val QUEUE_CAPACITY = 8

        fun create(
            audioData: ByteBuffer,
            startFrame: Long,
            desiredState: AtomicReference<PlaybackState>,
            volume: Float
        ): StreamingPlaybackSession = createInternal(audioData, desiredState, volume) { _ -> startFrame }

        /**
         * 以曲内秒数定位起播，供共享播放（音乐室/全服点播）中途接入同一进度喵。
         */
        fun createAtSeconds(
            audioData: ByteBuffer,
            startSeconds: Float,
            desiredState: AtomicReference<PlaybackState>,
            volume: Float
        ): StreamingPlaybackSession = createInternal(audioData, desiredState, volume) { stream ->
            if (startSeconds > 0f && stream.sampleRate > 0) {
                min((startSeconds * stream.sampleRate).toLong(), stream.totalSamples)
            } else 0L
        }

        private fun createInternal(
            audioData: ByteBuffer,
            desiredState: AtomicReference<PlaybackState>,
            volume: Float,
            startFrame: (AudioStream) -> Long
        ): StreamingPlaybackSession {
            val alPlayer = AlSourceManager()
            val stream = DecoderFactory.create(audioData) ?: throw IOException("Failed to create audio stream")
            return start(stream, alPlayer, desiredState, volume, startFrame)
        }

        internal fun start(
            stream: AudioStream,
            alPlayer: PlaybackSource,
            desiredState: AtomicReference<PlaybackState>,
            volume: Float,
            startFrame: (AudioStream) -> Long
        ): StreamingPlaybackSession {
            try {
                val frame = startFrame(stream)
                val sampleRate = stream.sampleRate
                val totalSamples = stream.totalSamples
                alPlayer.initialize()
                alPlayer.setVolume(volume)
                val queue: BlockingQueue<Any> = ArrayBlockingQueue(QUEUE_CAPACITY)
                val streamer = BufferStreamer(alPlayer, queue, stream.channels, frame, sampleRate)
                val shutdown = AtomicBoolean(false)
                val decoder = DecoderThread(stream, queue, shutdown, frame)
                val thread = Thread(decoder, "AC-Music-Decoder").apply { isDaemon = true }
                val session = StreamingPlaybackSession(
                    alPlayer, decoder, thread, queue, streamer, sampleRate, totalSamples, desiredState, shutdown
                )
                thread.start()
                return session
            } catch (failure: Throwable) {
                runCatching { alPlayer.destroy() }.exceptionOrNull()?.let(failure::addSuppressed)
                runCatching { stream.close() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
        }
    }
}
