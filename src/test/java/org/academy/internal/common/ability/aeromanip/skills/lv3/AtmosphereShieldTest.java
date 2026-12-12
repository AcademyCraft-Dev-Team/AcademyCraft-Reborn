package org.academy.internal.common.ability.aeromanip.skills.lv3;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AtmosphereShieldTest {
    @Test
    void regularShieldEffectsUseEightCompressedAirByDefault() {
        assertEquals(8.0f, AtmosphereShield.effectAirCost(8.0f));
        assertEquals(8.0f, AtmosphereShield.effectAirCost(Float.NaN));
        assertEquals(0.0f, AtmosphereShield.effectAirCost(-2.0f));
    }

    @Test
    void lowDamageThresholdIsStrictAndBasedOnCapacity() {
        assertTrue(AtmosphereShield.negates(Math.nextDown(10.2f), 510));
        assertFalse(AtmosphereShield.negates(10.2f, 510));
        assertFalse(AtmosphereShield.negates(4f, 100));
        assertFalse(AtmosphereShield.negates(0, 500));
        assertFalse(AtmosphereShield.negates(Float.NaN, 500));
        assertFalse(AtmosphereShield.negates(1, Double.NaN));
    }

    @Test
    void slidingCapCountsOnlyCommittedChargesEvenAcrossSecondBoundaries() {
        var budget = new AtmosphereShield.NegationBudget();
        assertEquals(20, AtmosphereShield.NegationBudget.ITERATION_POINTS);
        for (int hit = 0; hit < 8; hit++) {
            assertEquals(5, budget.due(hit < 2 ? 19 : 20, 102));
            budget.record(5);
        }
        assertEquals(0, budget.due(20, 102));
        assertEquals(0, budget.due(38, 102));
        assertEquals(5, budget.due(39, 102));
        budget.record(5);
        assertEquals(5, budget.due(39, 102));
        budget.record(5);
        assertEquals(0, budget.due(39, 102));
        assertEquals(5, budget.due(40, 102));
        assertEquals(5, budget.due(100, 102));
    }
}
