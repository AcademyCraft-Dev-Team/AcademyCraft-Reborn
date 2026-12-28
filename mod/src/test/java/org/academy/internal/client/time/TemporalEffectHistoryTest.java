package org.academy.internal.client.time;

import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.client.time.TemporalEffectHistory.History;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TemporalEffectHistoryTest {
    private final UUID id = UUID.randomUUID();
    private final History<String> history = new History<>(64, 48);

    private TemporalEffectHistory.Frame<String> recordFrame(UUID track, long tick, long firstTick) {
        var frame = history.recording(track, tick, firstTick);
        assertNotNull(frame);
        return frame;
    }

    @Test
    void branchingAndClosingOneTrackKeepsTheOthersGeometryAndSamples() {
        var other = UUID.randomUUID();
        var shared = new TemporalEffectHistory.SharedGeometry(48);
        history.begin();
        history.add(recordFrame(id, 3, 0), null, 8, shared, () -> "first");
        history.add(recordFrame(other, 3, 0), null, 8, shared, () -> "second");
        assertEquals("first", history.samples(id, 3).getFirst().data());
        history.branch(id, 2);
        history.forget(id);
        assertEquals("second", history.samples(other, 3).getFirst().data());
        history.begin();
        history.add(recordFrame(other, 4, 0), null, 8, shared, () -> "third");
        assertEquals("second", history.samples(other, 3).getFirst().data());
        assertEquals("third", history.samples(other, 4).getFirst().data());
    }

    @Test
    void earlyMasksDoNotAdvanceAgainWhenTheVisualPassStarts() {
        var masks = TemporalEffectHistory.Projection.<String>early(64, 48);
        masks.beginFrame();
        var first = masks.history.recording(id, 0, 0);
        assertNotNull(first);
        masks.history.add(first, null, 8, () -> "area");
        TemporalEffectHistory.beginVisuals();
        assertSame(first, masks.history.recording(id, 0, 0));
        masks.beginFrame();
        assertNull(masks.history.recording(id, 0, 0));
        masks.history.recording(id, 1, 0);
        assertTrue(masks.history.samples(id, 1).isEmpty());
        assertEquals("area", masks.history.samples(id, 0).getFirst().data());
        TemporalEffectHistory.forget(id);
        assertTrue(masks.history.samples(id, 0).isEmpty());
    }

    @Test
    void capturesOneRenderPerTickAndDoesNotResurrectPastAnEmptyFrame() {
        history.begin();
        var frame = recordFrame(id, 10, 10);
        history.add(frame, null, 8, () -> "core");
        history.add(recordFrame(id, 10, 10), null, 8, () -> "glow");
        history.begin();
        assertNull(history.recording(id, 10, 10));
        history.recording(id, 12, 10);
        assertTrue(history.samples(id, 9).isEmpty());
        assertEquals(2, history.samples(id, 10).size());
        assertEquals("glow", history.samples(id, 11).getLast().data());
        assertTrue(history.samples(id, 12).isEmpty());
        assertTrue(history.samples(id, 13).isEmpty());
        assertEquals("core", history.samples(id, 10).getFirst().data());
    }

    @Test
    void boundsBytesBeforeCopyingAndEvictsWholeFrames() {
        history.begin();
        var first = recordFrame(id, 0, 0);
        history.add(first, null, 32, () -> "first");
        history.add(first, null, 17, () -> fail("frame limit must reject before copying"));
        history.begin();
        history.add(recordFrame(id, 1, 0), null, 32, () -> "second");
        assertEquals("first", history.samples(id, 0).getFirst().data());
        history.begin();
        history.add(recordFrame(id, 2, 0), null, 32, () -> "third");
        assertTrue(history.samples(id, 0).isEmpty());
        assertEquals("second", history.samples(id, 1).getFirst().data());
        assertEquals("third", history.samples(id, 2).getFirst().data());
    }

    @Test
    void keepsTheInitialFrameForTheEntireInclusiveWindow() {
        history.begin();
        history.add(recordFrame(id, 0, 0), null, 1, () -> "initial");
        history.begin();
        history.recording(id, TemporalTimeline.MAX_TICKS, 0);
        assertFalse(history.samples(id, 0).isEmpty());
        history.begin();
        history.recording(id, TemporalTimeline.MAX_TICKS + 1L, 0);
        assertTrue(history.samples(id, 0).isEmpty());
    }

    @Test
    void sharedGeometryIsChargedOnceAndReleasedWithItsLastSample() {
        var mesh = new TemporalEffectHistory.SharedGeometry(48);
        history.begin();
        history.add(recordFrame(id, 0, 0), null, 8, mesh, () -> "rise");
        history.begin();
        history.add(recordFrame(id, 1, 0), null, 8, mesh, () -> "hold");
        assertEquals("rise", history.samples(id, 0).getFirst().data());
        history.begin();
        history.add(recordFrame(id, 2, 0), null, 8, mesh, () -> "fall");
        assertTrue(history.samples(id, 0).isEmpty());
        assertEquals("hold", history.samples(id, 1).getFirst().data());
        history.branch(id, 1);
        history.forget(id);
        history.begin();
        history.add(recordFrame(id, 3, 3), null, 8, mesh, () -> "again");
        history.begin();
        history.add(recordFrame(id, 4, 3), null, 9, () -> "other");
        assertTrue(history.samples(id, 3).isEmpty());
        assertEquals("other", history.samples(id, 4).getFirst().data());
    }

    @Test
    void branchReleasesTheTraversedFutureWhilePreservingThePausedSample() {
        history.begin();
        history.add(recordFrame(id, 2, 2), null, 32, () -> "paused");
        history.begin();
        history.add(recordFrame(id, 3, 2), null, 32, () -> "old");
        history.branch(id, 2);
        history.begin();
        history.add(recordFrame(id, 3, 2), null, 32, () -> "new");
        assertEquals("paused", history.samples(id, 2).getFirst().data());
        assertEquals("new", history.samples(id, 3).getFirst().data());
        history.begin();
        history.recording(id, 4, 3);
        assertTrue(history.samples(id, 2).isEmpty());
        history.forget(id);
        assertTrue(history.samples(id, 3).isEmpty());
        var next = UUID.randomUUID();
        history.add(recordFrame(next, 3, 3), null, 48, () -> "next");
        assertEquals("next", history.samples(next, 3).getFirst().data());
        history.clear();
        assertTrue(history.samples(next, 3).isEmpty());
    }
}
