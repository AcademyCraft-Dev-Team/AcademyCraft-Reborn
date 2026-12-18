package org.academy.internal.common.world.entity.misaka;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MisakaTrackingLedgerTest {
    @Test
    void removalNeedsTheCurrentSessionIdentityAndGeneration() {
        var ledger = new MisakaTrackingLedger();
        UUID session = UUID.randomUUID();
        UUID entity = UUID.randomUUID();
        assertTrue(ledger.start(session, 42, entity, 1, 1));
        assertFalse(ledger.stop(UUID.randomUUID(), 42, entity, 1, 2));
        assertFalse(ledger.stop(session, 42, UUID.randomUUID(), 1, 2));
        assertFalse(ledger.stop(session, 42, entity, 2, 2));
        assertFalse(ledger.stop(session, 41, entity, 1, 2));
        assertTrue(ledger.contains(42, entity, 1));
        assertTrue(ledger.stop(session, 42, entity, 1, 2));
        assertFalse(ledger.stop(session, 42, entity, 1, 3));
    }

    @Test
    void staleStatementsCannotRemoveAnEntityAfterReentryOrIdReuse() {
        var ledger = new MisakaTrackingLedger();
        UUID session = UUID.randomUUID();
        UUID entity = UUID.randomUUID();
        UUID replacement = UUID.randomUUID();
        assertTrue(ledger.start(session, 42, entity, 1, 1));
        assertTrue(ledger.stop(session, 42, entity, 1, 2));
        assertTrue(ledger.start(session, 42, replacement, 2, 3));
        assertFalse(ledger.stop(session, 42, entity, 1, 2));
        assertFalse(ledger.stop(session, 42, entity, 1, 4));
        assertFalse(ledger.start(session, 42, entity, 1, 4));
        assertTrue(ledger.contains(42, replacement, 2));
    }

    @Test
    void worldChangeRetainsReplayProtectionAndConnectionChangeResetsIt() {
        var ledger = new MisakaTrackingLedger();
        UUID session = UUID.randomUUID();
        UUID entity = UUID.randomUUID();
        assertTrue(ledger.start(session, 42, entity, 1, 20));
        ledger.clearWorld();
        assertFalse(ledger.start(session, 42, entity, 1, 19));
        assertFalse(ledger.stop(session, 42, entity, 1, 21));
        assertTrue(ledger.start(session, 42, entity, 2, 22));
        ledger.clear();
        assertTrue(ledger.start(UUID.randomUUID(), 42, entity, 1, 1));
    }

    @Test
    void invalidStatementsDoNotConsumeSequenceNumbers() {
        var ledger = new MisakaTrackingLedger();
        UUID session = UUID.randomUUID();
        UUID entity = UUID.randomUUID();
        assertFalse(ledger.start(session, 42, entity, 0, 1));
        assertFalse(ledger.start(session, 42, entity, 1, 0));
        assertTrue(ledger.start(session, 42, entity, 1, 1));
        assertFalse(ledger.stop(session, 42, UUID.randomUUID(), 1, Long.MAX_VALUE));
        assertTrue(ledger.stop(session, 42, entity, 1, 2));
    }
}
