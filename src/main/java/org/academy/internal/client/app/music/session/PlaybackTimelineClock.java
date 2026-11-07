package org.academy.internal.client.app.music.session;

import org.academy.internal.common.music.PlaybackTimeline;

import java.util.function.LongSupplier;

/** Maps a received server timeline onto the client game clock, including integrated-server pauses. */
public final class PlaybackTimelineClock {
    private final LongSupplier clientGameTime;
    private volatile Observation observation;

    private record Observation(PlaybackTimeline timeline, long clientGameTime, long serverGameTime) {
    }

    public PlaybackTimelineClock(LongSupplier clientGameTime) {
        this.clientGameTime = clientGameTime;
    }

    public void observe(PlaybackTimeline timeline, long serverGameTime) {
        observation = new Observation(timeline, clientGameTime.getAsLong(), serverGameTime);
    }

    public long estimatedServerGameTime() {
        var current = observation;
        return current == null ? 0L : estimatedServerGameTime(current);
    }

    public float expectedPositionSeconds() {
        var current = observation;
        if (current == null || current.timeline == null) return 0f;
        var position = current.timeline.expectedPositionSeconds(estimatedServerGameTime(current));
        var duration = current.timeline.entry().durationSeconds();
        return duration > 0 ? Math.min(position, duration) : position;
    }

    public void reset() {
        observation = null;
    }

    private long estimatedServerGameTime(Observation current) {
        return current.serverGameTime + Math.max(0L, clientGameTime.getAsLong() - current.clientGameTime);
    }
}
