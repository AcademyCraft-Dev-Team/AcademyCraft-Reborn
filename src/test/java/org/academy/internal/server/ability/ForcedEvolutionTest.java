package org.academy.internal.server.ability;

import io.netty.buffer.Unpooled;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.damage.DamageComposition;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution.Phase;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution.State;
import org.academy.internal.common.ability.electromaster.skystrike.SkyStrikeProfile;
import org.academy.internal.common.ability.electromaster.skystrike.SkyStrikeVisualPacket;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForcedEvolutionTest {
    @Test
    void onlyOnePhaseAppliesAndOnlyFixedDamageIsBoosted() {
        var state = new State(75, false);
        assertEquals(Phase.OFF, Phase.at(state.effectAge(74)));
        assertEquals(Phase.SASH, Phase.at(state.effectAge(75)));
        assertEquals(Phase.SASH, Phase.at(state.effectAge(75 + 1799)));
        assertEquals(Phase.WING, Phase.at(state.effectAge(75 + 1800)));
        assertEquals(Phase.WING, Phase.at(state.effectAge(75 + 2999)));
        assertEquals(Phase.ABYSS, Phase.at(state.effectAge(75 + 3000)));
        assertEquals(Phase.ABYSS, Phase.at(state.effectAge(75 + 3599)));
        assertEquals(Phase.OFF, Phase.at(state.effectAge(75 + 3600)));
        assertEquals(1200, ForcedEvolution.COOLDOWN);
        assertEquals(29, DamageComposition.scaleFixedPart(25, 5, Phase.SASH.damage));
        assertEquals(35, DamageComposition.scaleFixedPart(25, 5, Phase.WING.damage));
        assertEquals(45, DamageComposition.scaleFixedPart(25, 5, Phase.ABYSS.damage));
        assertEquals(21, 14 * Phase.ABYSS.range);
        assertEquals(9, 6 * Phase.ABYSS.range);
        assertEquals(3, 2 * Phase.ABYSS.range);
    }

    @Test
    void appearanceNeverChangesBonusesOrExpiresMastery() {
        var state = new State(75, true);
        assertEquals(-1, state.effectAge(74));
        assertEquals(-1, state.appearanceAge(74, true));
        for (long now : new long[]{75, 1875, 3075, 3675, 10_000_000_000L}) {
            int age = state.effectAge(now);
            assertEquals(Phase.ABYSS, Phase.at(age));
            assertEquals(2, Phase.at(age).damage);
            assertEquals(2, Phase.at(age).capacity(age));
            assertEquals(3, Phase.at(age).recovery(age));
            assertEquals(Phase.SASH, Phase.at(state.appearanceAge(now, true)));
            assertEquals(Phase.ABYSS, Phase.at(state.appearanceAge(now, false)));
            var timed = new State(75, false);
            assertEquals(timed.effectAge(now), timed.appearanceAge(now, true));
            assertEquals(timed.effectAge(now), timed.appearanceAge(now, false));
        }
        assertEquals(-1, State.OFF.effectAge(0));
        assertEquals(-1, State.OFF.appearanceAge(0, false));
    }

    @Test
    void syncedStatePreservesClockAndMastery() {
        var buffer = Unpooled.buffer();
        try {
            for (var state : new State[]{State.OFF, new State(0, false), new State(10_000_000_000L, true)}) {
                State.CODEC.encode(buffer, state);
                assertEquals(state, State.CODEC.decode(buffer));
                assertFalse(buffer.isReadable());
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    void strikePacketRetainsTheBoostedRadius() {
        var buffer = Unpooled.buffer();
        try {
            var packet = new SkyStrikeVisualPacket(Vec3.ZERO, 9L, SkyStrikeProfile.THUNDERCLAP, 14 * Phase.ABYSS.range);
            SkyStrikeVisualPacket.CODEC.encode(buffer, packet);
            var decoded = SkyStrikeVisualPacket.CODEC.decode(buffer);
            assertEquals(SkyStrikeProfile.THUNDERCLAP, decoded.profile());
            assertEquals(21f, decoded.radius());
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void ironSandRampsWithoutCompounding() {
        assertEquals(1, Phase.SASH.capacity(0));
        assertEquals(1.125f, Phase.SASH.capacity(10));
        assertEquals(1.25f, Phase.SASH.capacity(1799));
        assertEquals(1.25f, Phase.WING.capacity(1800));
        assertEquals(1.5f, Phase.WING.capacity(1820));
        assertEquals(1.5f, Phase.ABYSS.capacity(3000));
        assertEquals(2, Phase.ABYSS.capacity(3020));
        assertEquals(1.5f, Phase.SASH.recovery(20));
        assertEquals(2, Phase.WING.recovery(1820));
        assertEquals(3, Phase.ABYSS.recovery(3020));
        assertEquals(1, Phase.at(3600).recovery(3600));
    }

    @Test
    void intrinsicCapIsAPriceNotAnAbsorptionLimit() {
        var hit = IronSandResourceManager.guardHit(100, -1_000_000, 1000, 1, 200, 0);
        assertTrue(hit.fullyAbsorbed());
        assertEquals(100, hit.health());
        assertEquals(60, hit.cost());
        assertEquals(9, IronSandResourceManager.guardHit(100, 90, 500, .9, 200, 0).cost());
        var shortage = IronSandResourceManager.guardHit(100, 0, 25, 1, 200, 0);
        assertFalse(shortage.fullyAbsorbed());
        assertEquals(25, shortage.health());
        assertEquals(25, shortage.cost());
        assertFalse(IronSandResourceManager.guardHit(100, 0, 0, 1, 200, 0).fullyAbsorbed());
        assertFalse(IronSandResourceManager.guardHit(100, 0, 0, 1, 0, 0).fullyAbsorbed());
    }

    @Test
    void onlyCommittedPaymentsOfTheSameHitReduceItsRemainingPrice() {
        var first = IronSandResourceManager.guardHit(100, 60, 60, 1, 200, 0);
        var second = IronSandResourceManager.guardHit(100, 60, 20, 1, 200, first.cost());
        assertEquals(40, first.cost());
        assertEquals(20, second.cost());
        assertTrue(second.fullyAbsorbed());
        var covered = IronSandResourceManager.guardHit(100, 0, 0, 1, 200, first.cost() + second.cost());
        assertEquals(0, covered.cost());
        assertTrue(covered.fullyAbsorbed());
        var independent = IronSandResourceManager.guardHit(100, 60, 20, 1, 200, 0);
        assertFalse(independent.fullyAbsorbed());
        assertEquals(80, independent.health());
    }
}
