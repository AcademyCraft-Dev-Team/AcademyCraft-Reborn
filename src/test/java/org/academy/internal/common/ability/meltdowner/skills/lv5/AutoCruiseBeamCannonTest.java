package org.academy.internal.common.ability.meltdowner.skills.lv5;

import org.academy.internal.common.ability.meltdowner.beam.MeltdownerBeamDamage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AutoCruiseBeamCannonTest {
    @Test
    void delayedShotUsesReferenceDamageFormula() {
        assertEquals(11.0f, MeltdownerBeamDamage.calculate(
                AutoCruiseBeamCannon.BASE_DAMAGE,
                AutoCruiseBeamCannon.MAX_HEALTH_DAMAGE_RATIO,
                100.0f,
                1.0f,
                false
        ));
        assertEquals(16.0f, MeltdownerBeamDamage.calculate(
                AutoCruiseBeamCannon.BASE_DAMAGE,
                AutoCruiseBeamCannon.MAX_HEALTH_DAMAGE_RATIO,
                100.0f,
                1.0f,
                true
        ));
    }

    @Test
    void scanFireAndImpactDelayRemainBounded() {
        assertEquals(10, AutoCruiseBeamCannon.DETECT_INTERVAL_TICKS);
        assertEquals(2, AutoCruiseBeamCannon.FIRE_INTERVAL_TICKS);
        assertEquals(16.0, AutoCruiseBeamCannon.SCAN_RADIUS);
        assertEquals(1, AutoCruiseBeamCannon.attackDelay(0, 0));
        assertEquals(10, AutoCruiseBeamCannon.attackDelay(10, 1));
        assertEquals(1, AutoCruiseBeamCannon.attackDelay(1, 2));
        assertEquals(8, AutoCruiseBeamCannon.attackDelay(10, 2));
    }
}
