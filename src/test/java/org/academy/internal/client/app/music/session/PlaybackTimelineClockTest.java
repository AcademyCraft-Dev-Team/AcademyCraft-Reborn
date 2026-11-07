package org.academy.internal.client.app.music.session;

import org.academy.internal.common.music.PlaybackTimeline;
import org.academy.internal.common.music.SharedTrackEntry;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlaybackTimelineClockTest {
    private static final SharedTrackEntry TRACK =
            new SharedTrackEntry("local", "academy:test", "Title", "Artist", 200, false, "");

    @Test
    void lateJoinStartsAtServerPositionAndAdvancesOnClientTicks() {
        var clientTime = new AtomicLong(9000L);
        var clock = new PlaybackTimelineClock(clientTime::get);
        clock.observe(PlaybackTimeline.startedAt(TRACK, 1000L), 1400L);
        assertEquals(20f, clock.expectedPositionSeconds(), 0.001f);
        clientTime.addAndGet(100L);
        assertEquals(25f, clock.expectedPositionSeconds(), 0.001f);
    }

    @Test
    void unchangedGameClockDoesNotAdvanceDuringPausedGui() {
        var clientTime = new AtomicLong(5000L);
        var clock = new PlaybackTimelineClock(clientTime::get);
        clock.observe(PlaybackTimeline.resumedAt(TRACK, 1000L, 35f), 1100L);
        assertEquals(40f, clock.expectedPositionSeconds(), 0.001f);
        assertEquals(40f, clock.expectedPositionSeconds(), 0.001f);
        clientTime.addAndGet(20L);
        assertEquals(41f, clock.expectedPositionSeconds(), 0.001f);
    }

    @Test
    void cachedSyncResumesFromCurrentServerTimeInsteadOfReceiptTime() {
        var clientTime = new AtomicLong(5000L);
        var cached = new PlaybackTimelineClock(clientTime::get);
        var follower = new PlaybackTimelineClock(clientTime::get);
        var timeline = PlaybackTimeline.startedAt(TRACK, 1000L);
        cached.observe(timeline, 1200L);
        clientTime.addAndGet(600L);
        follower.observe(timeline, cached.estimatedServerGameTime());
        assertEquals(40f, follower.expectedPositionSeconds(), 0.001f);
    }

    @Test
    void pausedTimelineAndResetDoNotAdvance() {
        var clientTime = new AtomicLong(5000L);
        var clock = new PlaybackTimelineClock(clientTime::get);
        clock.observe(PlaybackTimeline.pausedAt(TRACK, 1000L, 42f), 1200L);
        clientTime.addAndGet(600L);
        assertEquals(42f, clock.expectedPositionSeconds(), 0.001f);
        clock.reset();
        assertEquals(0f, clock.expectedPositionSeconds(), 0.001f);
    }
}
