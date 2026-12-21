package org.academy.internal.server.ability;

import org.academy.api.common.damage.DamageComposition;
import org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.academy.internal.common.ability.teleport.effect.TeleportDamage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HealthDamageScalingTest {
    @Test
    void twoPointsOfPowerTripleOnlyTheFixedTerm() {
        assertEquals(650f, BloodflowReverse.Server.calculateDamage(1000f, 3f));
        assertEquals(700f, BloodflowReverse.Server.calculateDamage(2000f, 3f));
        assertEquals(560f, ZeroDimensionPoint.calculateDamage(1000f, 3f));
        assertEquals(310f, ZeroDimensionPoint.calculateDamage(500f, 3f));
    }

    @Test
    void passiveMultipliersLeaveHealthDamageIntact() {
        assertEquals(95f, TeleportDamage.fleshRipping(12f, 1000f, 3f, 1.25f));
        assertEquals(1250f, DamageComposition.scaleFixedPart(650f, 50f, 2f));
        assertEquals(50f, DamageComposition.scaleFixedPart(50f, 50f, 2f));
        assertEquals(50f, DamageComposition.scaleFixedPart(650f, 50f, 0f));
        assertEquals(40f, DamageComposition.scaleFixedPart(40f, 50f, 2f));
    }
}
