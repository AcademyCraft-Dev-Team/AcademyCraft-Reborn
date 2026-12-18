package org.academy.internal.server.effect;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CutDeathConfirmationTest {
    @Test
    void acceptedLethalHitCommitsOnlyAfterTheFinalCheck() {
        var confirmation = new CutDeathConfirmation();
        assertTrue(confirmation.complete(true, true, 0));
        assertEquals(CutDeathConfirmation.State.AWAITING_CONFIRMATION, confirmation.state());
        assertEquals(CutDeathConfirmation.State.COMMITTED, confirmation.settle(true, 0, false));
    }

    @Test
    void totemAndCancelledDeathCannotBecomeAFractureEvenIfHealthWasDepleted() {
        var totem = new CutDeathConfirmation();
        assertFalse(totem.complete(true, false, 1));
        assertEquals(CutDeathConfirmation.State.CANCELLED, totem.settle(true, 0, false));

        var cancelledDeath = new CutDeathConfirmation();
        assertFalse(cancelledDeath.complete(true, false, 0));
        assertEquals(CutDeathConfirmation.State.CANCELLED, cancelledDeath.settle(true, 0, false));
    }

    @Test
    void survivingOrRejectedHitCannotClaimALaterUnrelatedDeath() {
        var survivor = new CutDeathConfirmation();
        assertFalse(survivor.complete(true, false, 2));
        assertFalse(survivor.complete(true, true, 0));
        assertEquals(CutDeathConfirmation.State.CANCELLED, survivor.settle(true, 0, false));

        var rejected = new CutDeathConfirmation();
        assertFalse(rejected.complete(false, true, 0));
    }

    @Test
    void revivalOrTimeoutBetweenCompletionAndDispatchCancels() {
        var revived = new CutDeathConfirmation();
        assertTrue(revived.complete(true, true, 0));
        assertEquals(CutDeathConfirmation.State.CANCELLED, revived.settle(true, 5, false));

        var expired = new CutDeathConfirmation();
        assertTrue(expired.complete(true, true, 0));
        assertEquals(CutDeathConfirmation.State.CANCELLED, expired.settle(true, 0, true));
    }

    @Test
    void duplicateCompletionAndNonfiniteHealthNeverProduceAnotherCommit() {
        var confirmation = new CutDeathConfirmation();
        assertTrue(confirmation.complete(true, true, 0));
        assertFalse(confirmation.complete(true, true, 0));
        assertEquals(CutDeathConfirmation.State.CANCELLED, confirmation.settle(true, Float.NaN, false));

        var invalid = new CutDeathConfirmation();
        assertFalse(invalid.complete(true, true, Float.NEGATIVE_INFINITY));
    }

    @Test
    void abandonedPreparationExpiresWithoutAnyDamageCallback() {
        var confirmation = new CutDeathConfirmation();
        assertEquals(CutDeathConfirmation.State.PREPARED, confirmation.settle(false, 20, false));
        assertEquals(CutDeathConfirmation.State.CANCELLED, confirmation.settle(true, 0, true));
        assertFalse(confirmation.complete(true, true, 0));
    }
}
