package org.academy.internal.client.app.music.engine

import org.academy.internal.client.app.music.common.PlaybackState
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference

class AudioPlayer {
    @Volatile
    private var session: StreamingPlaybackSession? = null
    private val desiredState = AtomicReference(PlaybackState.IDLE)
    var volume: Float = 1.0f
        set(value) {
            field = value
            session?.setVolume(value)
        }

    val state: PlaybackState get() = desiredState.get()
    val currentTime: Float get() = session?.currentTime ?: 0f
    val totalDuration: Float get() = session?.totalDuration ?: 0f
    val isFinished: Boolean get() = session?.isFinished ?: true
    val hasSession: Boolean get() = session != null

    @Synchronized
    fun play(audioData: ByteBuffer, startFrame: Long) {
        stop()
        createSession(audioData, startFrame)
        desiredState.set(PlaybackState.PLAYING)
    }

    /**
     * 从曲内指定秒起播，共享播放同步用喵。
     */
    @Synchronized
    fun playAtSeconds(audioData: ByteBuffer, startSeconds: Float) {
        stop()
        session = StreamingPlaybackSession.createAtSeconds(audioData, startSeconds, desiredState, volume)
        desiredState.set(PlaybackState.PLAYING)
    }

    @Synchronized
    fun pause() {
        if (desiredState.get() == PlaybackState.PLAYING) desiredState.set(PlaybackState.PAUSED)
    }

    @Synchronized
    fun resume() {
        if (desiredState.get() == PlaybackState.PAUSED || (desiredState.get() == PlaybackState.IDLE && hasSession)) {
            desiredState.set(PlaybackState.PLAYING)
        }
    }

    @Synchronized
    fun togglePlayPause() {
        when (desiredState.get()) {
            PlaybackState.PLAYING -> pause()
            PlaybackState.PAUSED -> resume()
            PlaybackState.IDLE -> if (hasSession) resume()
        }
    }

    @Synchronized
    fun stop() {
        desiredState.set(PlaybackState.IDLE)
        val previous = session
        session = null
        previous?.destroy()
    }

    @Synchronized
    fun seek(audioData: ByteBuffer, timeRatio: Float) {
        val clampedRatio = timeRatio.coerceIn(0f, 1f)
        val current = session ?: createSession(audioData, 0L)
        val target = (clampedRatio * current.totalSamples).toLong()
        if (!current.seek(target)) {
            session = null
            current.destroy()
            createSession(audioData, target)
        }
    }

    @Synchronized
    fun update() {
        session?.let {
            it.update()
            if (it.isFinished) stop()
        }
    }

    private fun createSession(audioData: ByteBuffer, startFrame: Long): StreamingPlaybackSession {
        val newSession = StreamingPlaybackSession.create(audioData, startFrame, desiredState, volume)
        session = newSession
        return newSession
    }
}
