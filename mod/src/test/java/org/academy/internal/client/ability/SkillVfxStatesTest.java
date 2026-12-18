package org.academy.internal.client.ability;

import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.network.SkillVfxState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SkillVfxStatesTest {
    @Test
    void oneShotsRouteToDistinctPlayersWithOriginalPayloads() {
        var plasma = new SkillVfxState.Burst(Vec3.ZERO, Vec3.ZERO, 4, 2, 7, true);
        var shockwave = new SkillVfxState.Burst(Vec3.ZERO, new Vec3(1, 2, 3), 5, 1, 8, false);
        var smoke = new SkillVfxState.Smoke(Vec3.ZERO, 3, 1, 2, 30);
        var slash = new SkillVfxState.Slash(Vec3.ZERO, 5, 6, 2, 1, 7);
        var received = new ArrayList<SkillVfxState>();
        var playback = new SkillVfxStates.Playback(
                burst -> {
                    assertSame(plasma, burst);
                    received.add(burst);
                },
                burst -> {
                    assertSame(shockwave, burst);
                    received.add(burst);
                }, received::add, received::add);
        List<SkillVfxState> states = List.of(plasma, shockwave, smoke, slash);
        states.forEach(playback::dispatch);
        playback.dispatch(new SkillVfxState.End(Vec3.ZERO, false));
        assertEquals(states, received);
    }

    @Test
    void plasmaExtrapolatesOnlyFromLatestRevision() {
        var state = new SkillVfxState.Plasma(Vec3.ZERO, Vec3.ZERO, new Vec3(80, 0, 0), 1, 2, 0, true, 1, 1);
        var first = new SkillVfxStates.Snapshot<>(state, 1);
        assertEquals(25, first.elapsed(35));
        var next = first.update(state, 35);
        assertEquals(Vec3.ZERO, next.state().positionAt(next.elapsed(35)));
        assertEquals(new Vec3(4, 0, 0), next.state().positionAt(next.elapsed(37)));
        assertFalse(next.expired(135));
        assertTrue(next.expired(136));
    }

    @Test
    void beamFirstFireWindowSurvivesRevisionsWithoutExtending() {
        var first = new SkillVfxStates.Snapshot<>(beam(false), 1);
        var fired = first.update(beam(true), 45);
        assertEquals(0, fired.elapsed(45));
        assertEquals(48, fired.fireVisibleUntil());
        var refresh = fired.update(beam(true), 47);
        assertEquals(0, refresh.elapsed(47));
        assertEquals(48, refresh.fireVisibleUntil());
        assertEquals(53, new SkillVfxStates.Snapshot<>(beam(true), 50).fireVisibleUntil());
    }

    private static SkillVfxState.Beam beam(boolean fired) {
        return new SkillVfxState.Beam(Vec3.ZERO, 0, 0, 8, 1, 0, 10, 0, 1,
                fired ? 1 : 0, 0, 0, Vec3.ZERO, 1, 1, 0, 1);
    }
}
