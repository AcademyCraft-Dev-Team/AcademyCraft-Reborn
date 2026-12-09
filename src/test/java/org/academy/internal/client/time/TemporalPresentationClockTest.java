package org.academy.internal.client.time;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporalPresentationClockTest {
    @Test
    void monotonicAdvanceUnderStopSlowNormalAndAcceleratedRates() {
        double t = 100.0D;
        // Time-stop (0x): strictly frozen, zero jitter
        double frozen = TemporalPresentationClock.advanceTicks(t, 0.016D, 0.0D, false);
        assertEquals(t, frozen, 1.0e-12D);

        // Slow-motion (0.25x): smooth monotonic increment without sawtooth rewind
        double slow = TemporalPresentationClock.advanceTicks(t, 0.05D, 0.25D, false);
        assertEquals(100.25D, slow, 1.0e-9D);

        // Normal / time-immune player (1.0x): exact 20 ticks/sec
        double normal = TemporalPresentationClock.advanceTicks(t, 0.05D, 1.0D, false);
        assertEquals(101.0D, normal, 1.0e-9D);

        // Time-acceleration (4.0x): exact 80 ticks/sec
        double fast = TemporalPresentationClock.advanceTicks(t, 0.05D, 4.0D, false);
        assertEquals(104.0D, fast, 1.0e-9D);

        // Paused game freezes integration regardless of rate
        assertEquals(t, TemporalPresentationClock.advanceTicks(t, 0.05D, 4.0D, true), 1.0e-12D);
    }

    @Test
    void entityRateRespectsImmunityHoldAndVanillaFreezePrecedence() {
        // Time-immune player always plays at 1.0x even if held or vanilla-frozen
        assertEquals(1.0D, TemporalPresentationClock.resolveEntityRate(true, true, 0.0D, true), 1.0e-12D);
        assertEquals(1.0D, TemporalPresentationClock.resolveEntityRate(true, false, 4.0D, true), 1.0e-12D);

        // Non-immune entity under vanilla /tick freeze must stay frozen even with 0.5x or 4.0x Academy field
        assertEquals(0.0D, TemporalPresentationClock.resolveEntityRate(false, false, 0.5D, true), 1.0e-12D);
        assertEquals(0.0D, TemporalPresentationClock.resolveEntityRate(false, false, 4.0D, true), 1.0e-12D);

        // Non-immune held entity stays frozen
        assertEquals(0.0D, TemporalPresentationClock.resolveEntityRate(false, true, 2.0D, false), 1.0e-12D);

        // Normal non-immune entities follow Academy scale cleanly
        assertEquals(0.25D, TemporalPresentationClock.resolveEntityRate(false, false, 0.25D, false), 1.0e-12D);
        assertEquals(4.0D, TemporalPresentationClock.resolveEntityRate(false, false, 4.0D, false), 1.0e-12D);
        assertEquals(0.0D, TemporalPresentationClock.resolveEntityRate(false, false, -1.0D, false), 1.0e-12D);
    }

    @Test
    void spatialRateRespectsVanillaFreezeAndPauseRegardlessOfAcademyScale() {
        assertEquals(0.0D, TemporalPresentationClock.resolveSpatialRate(0.5D, false, false), 1.0e-12D);
        assertEquals(0.0D, TemporalPresentationClock.resolveSpatialRate(4.0D, false, false), 1.0e-12D);
        assertEquals(0.0D, TemporalPresentationClock.resolveSpatialRate(4.0D, true, true), 1.0e-12D);
        assertEquals(0.25D, TemporalPresentationClock.resolveSpatialRate(0.25D, true, false), 1.0e-12D);
        assertEquals(4.0D, TemporalPresentationClock.resolveSpatialRate(4.0D, true, false), 1.0e-12D);
        assertEquals(0.0D, TemporalPresentationClock.resolveSpatialRate(Double.NaN, true, false), 1.0e-12D);
    }

    @Test
    void clampsLagSpikesAndRejectsInvalidDeltas() {
        double t = 50.0D;
        // 5-second hitch is clamped to 0.10s (2 ticks at 1.0x)
        assertEquals(52.0D, TemporalPresentationClock.advanceTicks(t, 5.0D, 1.0D, false), 1.0e-9D);
        assertEquals(t, TemporalPresentationClock.advanceTicks(t, Double.NaN, 1.0D, false), 1.0e-12D);
        assertEquals(t, TemporalPresentationClock.advanceTicks(t, -0.05D, 1.0D, false), 1.0e-12D);
        assertEquals(t, TemporalPresentationClock.advanceTicks(t, 0.05D, Double.POSITIVE_INFINITY, false), 1.0e-12D);
        assertTrue(TemporalPresentationClock.sampleRealDeltaSeconds(100L, 50L, false) == 0.0D);
        assertEquals(0.10D, TemporalPresentationClock.sampleRealDeltaSeconds(0L, 1_000_000_000L, false), 1.0e-9D);
    }
}
