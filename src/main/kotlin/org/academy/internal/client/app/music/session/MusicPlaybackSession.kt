package org.academy.internal.client.app.music.session

import org.academy.internal.client.app.music.backend.MusicPlayerBackend
import org.academy.internal.client.app.music.common.PlaybackController
import java.util.concurrent.atomic.AtomicInteger

/** Coordinates explicit local playback with the two shared playback sessions. */
object MusicPlaybackSession {
    private val localRequest = AtomicInteger()

    fun startLocalPlayback(): Int {
        val request = localRequest.incrementAndGet()
        if (JukeboxSessionController.subscribed) JukeboxSessionController.setSubscribed(false)
        if (RoomSessionController.roomState != null) RoomSessionController.leaveRoom()
        val backend = MusicPlayerBackend.getInstance()
        backend.setPlaybackController(PlaybackController.LOCAL)
        backend.stop()
        return request
    }

    fun isLocalPlaybackCurrent(request: Int): Boolean =
        localRequest.get() == request &&
                MusicPlayerBackend.getInstance().playbackController == PlaybackController.LOCAL

    fun cancelPendingLocalPlayback() {
        localRequest.incrementAndGet()
    }
}
