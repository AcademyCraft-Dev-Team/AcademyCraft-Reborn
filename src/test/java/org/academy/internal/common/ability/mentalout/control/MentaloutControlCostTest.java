package org.academy.internal.common.ability.mentalout.control;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MentaloutControlCostTest {
    private static void assertMultiplier(float expected, float maxHealth, float abilityStrength) {
        assertEquals(expected, MentaloutControlCost.multiplierFor(maxHealth, abilityStrength), 0.0001f);
    }

    @Test
    void scalesLogarithmicallyAboveTheBaseThreshold() {
        assertMultiplier(0.5f, -10.0f, 1.0f);
        assertMultiplier(0.5f, 10.0f, 1.0f);
        assertMultiplier(1.25f, 20.0f, 1.0f);
        assertMultiplier(2.0f, 40.0f, 1.0f);
        assertMultiplier(3.5f, 160.0f, 1.0f);
        assertMultiplier(5.0f, 640.0f, 1.0f);
        assertMultiplier(6.5f, 2_560.0f, 1.0f);
    }

    @Test
    void staysContinuousAtFormerTierBoundaries() {
        assertMultiplier(0.5010815f, 10.01f, 1.0f);
        assertMultiplier(2.0002705f, 40.01f, 1.0f);
        assertMultiplier(3.5000677f, 160.01f, 1.0f);
        assertMultiplier(5.000017f, 640.01f, 1.0f);
    }

    @Test
    void capsExtremeAndNonFiniteHealth() {
        assertMultiplier(16f, Float.MAX_VALUE, 1f);
        assertMultiplier(16f, Float.POSITIVE_INFINITY, 1f);
        assertMultiplier(16f, Float.NaN, 1f);
    }

    @Test
    void abilityStrengthScalesTheBaseThreshold() {
        assertMultiplier(0.5f, 15.0f, 1.5f);
        assertMultiplier(2.0f, 60.0f, 1.5f);
        assertMultiplier(3.5f, 240.0f, 1.5f);
        assertMultiplier(0.5f, 20.0f, 2.0f);
        assertMultiplier(2.0f, 80.0f, 2.0f);
    }

    @Test
    void invalidStrengthFallsBackToNormalThresholds() {
        assertMultiplier(1.25f, 20.0f, 0.0f);
        assertMultiplier(1.25f, 20.0f, Float.NaN);
    }
}
