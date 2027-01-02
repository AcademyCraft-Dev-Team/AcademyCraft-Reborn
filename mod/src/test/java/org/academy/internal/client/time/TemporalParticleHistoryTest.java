package org.academy.internal.client.time;

import org.academy.internal.common.network.TemporalVisualFields.Field;
import org.junit.jupiter.api.Test;

import static org.academy.internal.common.network.TemporalVisualFields.PARTICLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporalParticleHistoryTest {
    @Test
    void sharesOneBudgetInCaptureOrderAcrossUnrelatedTickCounters() {
        var budget = new TemporalParticleHistory.Budget<Object, String>(3);
        var first = new TemporalParticleHistory.Frames<>(budget);
        var second = new TemporalParticleHistory.Frames<>(budget);
        var particle = new Object();
        first.begin(100, 100);
        first.put(particle, "oldest");
        second.begin(0, 0);
        second.put(particle, "second");
        first.begin(101, 100);
        first.put(particle, "newer");
        second.begin(1, 0);
        second.put(particle, "newest");
        assertTrue(first.at(100).isEmpty());
        assertEquals("second", second.at(0).get(particle));
        assertEquals("newer", first.at(101).get(particle));
        assertEquals("newest", second.at(1).get(particle));
    }

    @Test
    void protectsPlayingHistoryAndReleasesSamplesOnBranchAndClose() {
        var budget = new TemporalParticleHistory.Budget<Object, Integer>(2);
        var first = new TemporalParticleHistory.Frames<>(budget);
        var second = new TemporalParticleHistory.Frames<>(budget);
        var particle = new Object();
        first.begin(1, 0);
        first.put(particle, 1);
        first.begin(2, 0);
        first.put(particle, 2);
        first.hold();
        second.begin(1, 0);
        second.put(particle, 3);
        assertTrue(second.at(1).isEmpty());
        assertEquals(1, first.at(1).get(particle));
        first.branch(1);
        second.put(particle, 4);
        assertEquals(4, second.at(1).get(particle));
        first.clear();
        second.begin(2, 0);
        second.put(particle, 5);
        assertEquals(4, second.at(1).get(particle));
        assertEquals(5, second.at(2).get(particle));
    }

    @Test
    void reverseCrossesDeathAndBirthWithoutTreatingMissingPacketsAsDeath() {
        var frames = new TemporalParticleHistory.Frames<Object, Integer>(12);
        var particle = new Object();
        frames.begin(2, 0);
        frames.put(particle, 0);
        frames.begin(3, 0);
        frames.put(particle, 1);
        frames.begin(5, 0);
        assertTrue(frames.at(6).isEmpty());
        assertTrue(frames.at(5).isEmpty());
        assertEquals(1, frames.at(4).get(particle));
        assertEquals(0, frames.at(2).get(particle));
        assertTrue(frames.at(1).isEmpty());
    }

    @Test
    void equalLookingParticlesKeepDistinctHistoriesAndEvictionDropsWholeTicks() {
        var frames = new TemporalParticleHistory.Frames<String, Integer>(3);
        var first = new String("flame");
        var second = new String("flame");
        frames.begin(7, 0);
        frames.put(first, 0);
        frames.put(second, 1);
        frames.put(first, 2);
        frames.begin(8, 0);
        frames.put(first, 3);
        assertEquals(2, frames.at(7).get(first));
        assertEquals(1, frames.at(7).get(second));
        frames.put(second, 4);
        assertTrue(frames.at(7).isEmpty());
        assertEquals(2, frames.at(8).size());
    }

    @Test
    void recordingAfterSeekDiscardsTheOldFutureAndReleasesItsBudget() {
        var frames = new TemporalParticleHistory.Frames<Object, String>(2);
        var particle = new Object();
        frames.begin(10, 0);
        frames.put(particle, "base");
        frames.begin(11, 0);
        frames.put(particle, "old future");
        frames.branch(10);
        assertEquals("base", frames.at(11).get(particle));
        frames.begin(11, 0);
        frames.put(particle, "new future");
        assertEquals("base", frames.at(10).get(particle));
        assertEquals("new future", frames.at(11).get(particle));
        frames.begin(12, 11);
        assertTrue(frames.at(10).isEmpty());
        frames.clear();
        assertTrue(frames.at(11).isEmpty());
    }

    @Test
    void replayInterpolatesTowardTheEarlierStateAndHoldsAtRest() {
        assertEquals(0.0F, TemporalParticleHistory.phase(13, 9, 13.1));
        assertEquals(0.25F, TemporalParticleHistory.phase(13, 9, 12.0));
        assertEquals(0.75F, TemporalParticleHistory.phase(10, 9, 9.25));
        assertEquals(1.0F, TemporalParticleHistory.phase(10, 9, 8.5));
        assertEquals(1.0F, TemporalParticleHistory.phase(9, 9, 9.0));
    }

    @Test
    void emitterImmunitySkipsOnlyOneMatchingReplayPause() {
        var replay = new Field(PARTICLE, 0, 0, 0, 0, 5);
        var slow = new Field(PARTICLE, 0.25, 0, 0, 0, 0);
        var other = new Field(PARTICLE, 0, 0, 0, 0, 3);
        var overlap = new Field[]{replay, slow, other};
        assertEquals(0, TemporalSpatialPresentation.scale(overlap, PARTICLE, 4, 0, 0, null));
        assertEquals(0.25, TemporalSpatialPresentation.scale(overlap, PARTICLE, 4, 0, 0, replay::equals));
        assertEquals(0, TemporalSpatialPresentation.scale(overlap, PARTICLE, 2, 0, 0, replay::equals));
        assertEquals(0.25, TemporalSpatialPresentation.scale(overlap, PARTICLE, 6, 0, 0, null));
        assertEquals(0, TemporalSpatialPresentation.scale(
                new Field[]{replay, replay}, PARTICLE, 4, 0, 0, replay::equals));
    }
}
