package org.academy.internal.common.ability.aeromanip.charge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AeromanipChargeTierTest {
    @Test
    void chargeThresholdsUseServerTickBoundaries() {
        assertEquals(AeromanipChargeTier.INSTANT, AeromanipChargeTier.fromTicks(-1));
        assertEquals(AeromanipChargeTier.INSTANT, AeromanipChargeTier.fromTicks(7));
        assertEquals(AeromanipChargeTier.HALF, AeromanipChargeTier.fromTicks(8));
        assertEquals(AeromanipChargeTier.HALF, AeromanipChargeTier.fromTicks(23));
        assertEquals(AeromanipChargeTier.FULL, AeromanipChargeTier.fromTicks(24));
    }

    @Test
    void laminarCutterKeepsItsShorterThresholds() {
        assertEquals(AeromanipChargeTier.INSTANT, AeromanipChargeTier.fromTicks(5, true));
        assertEquals(AeromanipChargeTier.HALF, AeromanipChargeTier.fromTicks(6, true));
        assertEquals(AeromanipChargeTier.HALF, AeromanipChargeTier.fromTicks(15, true));
        assertEquals(AeromanipChargeTier.FULL, AeromanipChargeTier.fromTicks(16, true));
    }
}
