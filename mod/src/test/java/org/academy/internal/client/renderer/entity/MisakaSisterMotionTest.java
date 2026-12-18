package org.academy.internal.client.renderer.entity;

import org.academy.internal.client.renderer.entity.MisakaSisterRenderer.Motion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MisakaSisterMotionTest {
    @Test
    void rewindsAcrossLoopBoundaryWithoutMixingUnrelatedClips() {
        var beforeWrap = new Motion("walk", 0.95, false);
        var afterWrap = new Motion("walk", 0.05, false);
        assertEquals(0.025, beforeWrap.secondsAt(afterWrap, 0.75F, 1), 1.0E-6);
        assertEquals(0.975, beforeWrap.secondsAt(afterWrap, 0.25F, 1), 1.0E-6);
        var jump = new Motion("jump", 0.3, false);
        assertEquals(0.3, afterWrap.secondsAt(jump, 0.75F, 0.4167), 1.0E-6);
        assertEquals(0.05, afterWrap.secondsAt(jump, 0.25F, 1), 1.0E-6);
    }
}
