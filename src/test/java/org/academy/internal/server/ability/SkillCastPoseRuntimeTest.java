package org.academy.internal.server.ability;

import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.server.ability.SkillCastPoseRuntime.LoopSource;
import org.academy.internal.server.ability.SkillCastPoseRuntime.PoseUpdate;
import org.academy.internal.server.ability.SkillCastPoseRuntime.State;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.academy.internal.common.network.SkillCastPosePacket.*;
import static org.junit.jupiter.api.Assertions.*;

class SkillCastPoseRuntimeTest {
    private static final SkillCastPoseId CHARGE = SkillCastPoseId.ELECTRO_COIN_CHARGE;
    private static final SkillCastPoseId FIRE = SkillCastPoseId.ELECTRO_RAILGUN_FIRE;
    private static final LoopSource FIRST = new LoopSource(CHARGE, SkillCastPoseRuntimeTest.class);
    private static final LoopSource SECOND = new LoopSource(CHARGE, State.class);

    @Test
    void clampsAndThrottlesAgainstTheLastBroadcast() {
        assertEquals(0.0f, SkillCastPoseRuntime.clampProgress(Float.NaN));
        assertEquals(0.0f, SkillCastPoseRuntime.clampProgress(Float.NEGATIVE_INFINITY));
        assertEquals(1.0f, SkillCastPoseRuntime.clampProgress(Float.POSITIVE_INFINITY));
        var state = new State();
        assertCharge(state.updateCharge(FIRST, -2.0f, 10), 0);
        assertNull(state.updateCharge(FIRST, 0.04f, 11));
        assertCharge(state.updateCharge(FIRST, 0.08f, 12), 0.08f);
        assertNull(state.updateCharge(FIRST, 0.08f, 13));
        assertNull(state.updateCharge(FIRST, 0.08f, 14));
        assertCharge(state.updateCharge(FIRST, 0.08f, 15), 0.08f);
        assertCharge(state.beginCharge(FIRST, 0.99f, 16), 0.99f);
        assertCharge(state.updateCharge(FIRST, 2, 17), 1);
        assertNull(state.updateCharge(FIRST, 1, 18));
        assertCharge(state.updateCharge(FIRST, 0.8f, 19), 0.8f);
    }

    @Test
    void releaseProducesOneShotAndResumesTheOtherSourceWithItsLatestProgress() {
        var state = new State();
        assertCharge(state.beginCharge(SECOND, 0.2f, 10), 0.2f);
        assertCharge(state.beginCharge(FIRST, 0.5f, 11), 0.5f);
        assertNull(state.updateCharge(SECOND, 0.6f, 12));
        assertEquals(new PoseUpdate(FIRE, (byte) (FLAG_ACTIVE | FLAG_MIRROR_HAND), 4, -0.5f, 0),
                state.releaseCharge(FIRST, FIRE, 4, -0.5f, true, 13));
        assertNull(state.updateCharge(SECOND, 0.7f, 14));
        assertNull(state.refresh(16));
        assertCharge(state.refresh(17), 0.7f);
        assertNull(state.endCharge(FIRST, 18));
        assertCleared(state.endCharge(SECOND, 18));
    }

    @Test
    void invalidReleaseFallsBackToTopLoopOrClearAndRespectsActiveOneShot() {
        var state = new State();
        assertCharge(state.beginCharge(SECOND, 0.2f, 10), 0.2f);
        assertCharge(state.beginCharge(FIRST, 0.5f, 11), 0.5f);
        assertCharge(state.releaseCharge(FIRST, SkillCastPoseId.NONE, 4, 0, false, 12), 0.2f);
        assertCleared(state.releaseCharge(SECOND, FIRE, 0, 0, false, 13));
        state.trigger(FIRE, 4, 0, false, 14);
        assertNull(state.beginCharge(FIRST, 0.2f, 15));
        assertNull(state.releaseCharge(FIRST, SkillCastPoseId.NONE, 4, 0, false, 16));
        assertCleared(state.refresh(18));
        var loop = new PoseUpdate(CHARGE, (byte) (FLAG_ACTIVE | FLAG_LOOPING), 30, 0, 0);
        assertEquals(loop, state.setLoop(FIRST, 19));
        assertNull(state.endCharge(FIRST, 20));
        assertEquals(loop, state.refresh(21));
    }

    private static void assertCharge(@Nullable PoseUpdate update, float progress) {
        assertEquals(new PoseUpdate(CHARGE, (byte) (FLAG_ACTIVE | FLAG_LOOPING | FLAG_CHARGING), 30, 0, progress),
                update);
    }

    private static void assertCleared(@Nullable PoseUpdate update) {
        assertEquals(new PoseUpdate(SkillCastPoseId.NONE, (byte) 0, 0, 0, 0), update);
    }
}
