package org.academy.internal.client.render.vfx;

import org.academy.internal.client.render.vfx.WingVfx.MeshFrame;
import org.academy.internal.client.render.vfx.WingVfx.SweepAnimation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WingMeshFrameTest {
    @Test
    void rewindsPrunedSweepsUsingTheRecordedVisualClock() {
        var live = new SweepAnimationTimeline<SweepAnimation>();
        live.enqueue(42, 100, new SweepAnimation(true, 5, -15));
        var first = new MeshFrame(102, false, true, false, List.of(), live.entries(42));
        var second = new MeshFrame(106, false, true, false, List.of(), live.entries(42));
        live.prune(110, 10, id -> true);
        assertTrue(live.entries(42).isEmpty());

        var later = first.interpolate(second, 0.75F);
        var earlier = first.interpolate(second, 0.25F);
        var sweep = earlier.sweeps(WingKind.PLATINUM).getFirst();
        assertTrue(sweep.payload().leftWing());
        assertEquals(-15, sweep.payload().pitchOffsetDeg());
        assertEquals(0.5F, SweepAnimationTimeline.progress(sweep, later.tick(), 10));
        assertEquals(0.3F, SweepAnimationTimeline.progress(sweep, earlier.tick(), 10));
        assertEquals(earlier, first.interpolate(second, 0.25F));
        assertTrue(earlier.sweeps(WingKind.STORM).isEmpty());
        assertTrue(live.entries(42).isEmpty());
    }

    @Test
    void restoresHistoricalMeshSwitchesWithoutEnablingGraphWings() {
        var first = new MeshFrame(20, true, false, true, List.of(), List.of());
        var second = new MeshFrame(20.5, false, true, false, List.of(), List.of());
        var earlier = first.interpolate(second, 0.25F);
        assertEquals(20.125, earlier.tick());
        assertTrue(earlier.active(WingKind.STORM));
        assertTrue(earlier.darkmatter());
        assertFalse(earlier.active(WingKind.PLATINUM));
        assertFalse(earlier.active(WingKind.WHITE));
        assertFalse(earlier.active(WingKind.BLACK));
        var later = first.interpolate(second, 0.75F);
        assertTrue(later.active(WingKind.PLATINUM));
        assertFalse(later.active(WingKind.STORM));
        assertFalse(later.darkmatter());
    }
}
