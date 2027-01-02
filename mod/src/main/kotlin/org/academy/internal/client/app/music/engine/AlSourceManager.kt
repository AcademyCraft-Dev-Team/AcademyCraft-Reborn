package org.academy.internal.client.app.music.engine

import org.lwjgl.openal.AL11
import java.nio.ByteBuffer
import java.util.*

internal interface PlaybackSource {
    val bufferIds: IntArray
    val processedBufferCount: Int
    val queuedBufferCount: Int
    val currentTimeOffset: Float
    val isPlaying: Boolean
    fun initialize()
    fun destroy()
    fun play()
    fun pause()
    fun stop()
    fun queueBuffer(bufferId: Int, format: Int, data: ByteBuffer, sampleRate: Int)
    fun unqueueSingleProcessedBuffer(): Int
    fun getBufferSize(bufferId: Int): Int
    fun setVolume(value: Float)
}

class AlSourceManager : PlaybackSource {
    private var alSource = -1
    override val bufferIds: IntArray = IntArray(BUFFER_COUNT)
    private var volume = 1.0f

    override fun initialize() {
        if (isValid) return
        alSource = AL11.alGenSources()
        check(alSource > 0) { "Cannot allocate OpenAL source" }
        AL11.alGenBuffers(bufferIds)
        check(bufferIds.all { it > 0 }) { "Cannot allocate OpenAL buffers" }
        AL11.alSourcef(alSource, AL11.AL_GAIN, volume)
    }

    override fun destroy() {
        val source = alSource
        if (source <= 0) return
        alSource = -1
        try {
            AL11.alDeleteSources(source)
        } finally {
            val allocated = bufferIds.filter { it > 0 }.toIntArray()
            Arrays.fill(bufferIds, 0)
            if (allocated.isNotEmpty()) AL11.alDeleteBuffers(allocated)
        }
    }

    override fun play() {
        if (isValid) AL11.alSourcePlay(alSource)
    }

    override fun pause() {
        if (isValid) AL11.alSourcePause(alSource)
    }

    override fun stop() {
        if (isValid) {
            AL11.alSourceStop(alSource)
            resetBufferQueue()
        }
    }

    fun resetBufferQueue() {
        if (isValid) AL11.alSourcei(alSource, AL11.AL_BUFFER, 0)
    }

    override fun queueBuffer(bufferId: Int, format: Int, data: ByteBuffer, sampleRate: Int) {
        if (isValid) {
            AL11.alBufferData(bufferId, format, data, sampleRate)
            AL11.alSourceQueueBuffers(alSource, bufferId)
        }
    }

    override fun unqueueSingleProcessedBuffer(): Int {
        if (!isValid || processedBufferCount == 0) return 0
        return AL11.alSourceUnqueueBuffers(alSource)
    }

    override val processedBufferCount: Int
        get() = if (isValid) AL11.alGetSourcei(alSource, AL11.AL_BUFFERS_PROCESSED) else 0

    override val queuedBufferCount: Int
        get() = if (isValid) AL11.alGetSourcei(alSource, AL11.AL_BUFFERS_QUEUED) else 0

    override fun getBufferSize(bufferId: Int): Int {
        return if (isValid) AL11.alGetBufferi(bufferId, AL11.AL_SIZE) else 0
    }

    override val currentTimeOffset: Float
        get() = if (isValid) AL11.alGetSourcef(alSource, AL11.AL_SEC_OFFSET) else 0f

    override fun setVolume(value: Float) {
        volume = value
        if (isValid) AL11.alSourcef(alSource, AL11.AL_GAIN, volume)
    }

    val isValid: Boolean
        get() = alSource != -1 && AL11.alIsSource(alSource)

    override val isPlaying: Boolean
        get() = isValid && AL11.alGetSourcei(alSource, AL11.AL_SOURCE_STATE) == AL11.AL_PLAYING

    companion object {
        private const val BUFFER_COUNT = 4
    }
}
