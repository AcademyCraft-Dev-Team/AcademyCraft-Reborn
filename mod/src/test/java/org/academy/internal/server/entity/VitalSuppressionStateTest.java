package org.academy.internal.server.entity;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VitalSuppressionStateTest {
    @Test
    void movingBetweenWorldClocksPreservesRemainingLifetimeAndSourceTokens() {
        var state = new VitalSuppressionState();
        long timed = state.acquire(FIRST, 30, 100, 1200);
        long permanent = state.acquire(SECOND, 20, 100, -1);
        state.rebaseClock(900);
        assertTrue(state.active(FIRST, timed, 2199));
        assertFalse(state.active(FIRST, timed, 2200));
        assertTrue(state.active(SECOND, permanent, 2200));
        state.release(SECOND, permanent);
        assertEquals(Float.POSITIVE_INFINITY, state.ceiling(2200));
    }
    @Test
    void permanentAndSixtySecondSourcesExpireIndependently() {
        var state = new VitalSuppressionState();
        long permanent = state.acquire(FIRST, 40, 10, -1);
        state.acquire(SECOND, 30, 10, 1200);
        assertEquals(30, state.ceiling(1209));
        assertEquals(40, state.ceiling(1210));
        assertTrue(state.active(FIRST, permanent, 1_000_000));
        state.release(FIRST, permanent);
        assertEquals(Float.POSITIVE_INFINITY, state.ceiling(1_000_000));
    }

    private static final ResourceLocation FIRST = ResourceLocation.fromNamespaceAndPath("academy", "first");
    private static final ResourceLocation SECOND = ResourceLocation.fromNamespaceAndPath("academy", "second");

    @Test
    void readsAndDuplicateReceiptsDoNotChargeTheLossAgain() {
        var state = new VitalSuppressionState();
        state.acquire(FIRST, 40, 0, 100);
        state.committed(30, 1);
        for (int index = 0; index < 100; index++) {
            assertEquals(30, state.ceiling(1));
        }
        state.committed(30, 1);
        assertEquals(30, state.ceiling(1));
    }

    @Test
    void acceptedRecoveryCannotRaiseAnActiveCeiling() {
        var state = new VitalSuppressionState();
        state.acquire(FIRST, 40, 0, 100);
        state.committed(30, 1);
        state.committed(40, 2);
        assertEquals(30, state.ceiling(2));
        assertEquals(Float.POSITIVE_INFINITY, state.ceiling(100));
    }

    @Test
    void sourcesReleaseIndependentlyAndStaleLeaseCannotReleaseSuccessor() {
        var state = new VitalSuppressionState();
        long first = state.acquire(FIRST, 40, 0, 100);
        long second = state.acquire(SECOND, 40, 0, 100);
        state.committed(30, 1);
        long successor = state.acquire(FIRST, 40, 2, 100);
        state.release(FIRST, first);
        assertTrue(state.active(FIRST, successor, 2));
        state.release(FIRST, successor);
        assertTrue(state.active(SECOND, second, 2));
        assertEquals(30, state.ceiling(2));
        state.release(SECOND, second);
        assertEquals(Float.POSITIVE_INFINITY, state.ceiling(2));
    }

    @Test
    void refreshingPreservesTheCeilingAndCannotReviveAnExpiredLease() {
        var state = new VitalSuppressionState();
        long token = state.acquire(FIRST, 40, 0, 5);
        state.committed(30, 1);
        assertTrue(state.refresh(FIRST, token, 4, 10));
        assertEquals(30, state.ceiling(8));
        assertFalse(state.refresh(FIRST, token, 14, 10));
        assertEquals(Float.POSITIVE_INFINITY, state.ceiling(14));
    }

    @Test
    void zeroIsCommittedWhileInvalidReceiptsAreIgnored() {
        var state = new VitalSuppressionState();
        state.acquire(FIRST, 40, 0, 100);
        state.committed(Float.NaN, 1);
        state.committed(Float.POSITIVE_INFINITY, 1);
        state.committed(-1, 1);
        assertEquals(40, state.ceiling(1));
        state.committed(0, 2);
        assertEquals(0, state.ceiling(2));
        state.committed(40, 3);
        assertEquals(0, state.ceiling(3));
    }

    @Test
    void expiredSourcesAreIgnoredByPureQueriesAndPrunedByMaintenance() {
        var state = new VitalSuppressionState();
        state.acquire(FIRST, 10, 0, 1);
        long second = state.acquire(SECOND, 30, 1, 5);
        assertEquals(30, state.ceiling(1));
        assertTrue(state.active(SECOND, second, 1));
        assertFalse(state.prune(1));
        assertTrue(state.prune(6));
        assertEquals(Float.POSITIVE_INFINITY, state.ceiling(6));
    }
}
