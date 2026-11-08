package org.academy.api.server.ability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AbilityCpAccountTest {
    @Test
    void rejectedOuterWriteRefundsOnlyItsOwnReservation() {
        var account = new AbilityCpAccount(100);
        var maintenance = account.reserve(40, -1);
        var outer = account.debit(20);
        assertNotNull(outer);
        var outerToken = account.occupations().getLast().token();
        var inner = account.debit(10);
        assertNotNull(inner);
        var innerToken = account.occupations().getLast().token();
        inner.commit();
        outer.rollback();
        assertEquals(50, account.current());
        assertTrue(account.occupations().stream().anyMatch(value -> value.token().equals(maintenance)));
        assertTrue(account.occupations().stream().anyMatch(value -> value.token().equals(innerToken)));
        assertFalse(account.occupations().stream().anyMatch(value -> value.token().equals(outerToken)));
    }

    @Test
    void receiptCompletionIsIdempotentAndCommitPreventsRollback() {
        var account = new AbilityCpAccount(100);
        var accepted = account.debit(30);
        assertNotNull(accepted);
        accepted.commit();
        accepted.commit();
        accepted.rollback();
        assertEquals(70, account.current());
        var rejected = account.debit(10);
        assertNotNull(rejected);
        rejected.rollback();
        rejected.rollback();
        rejected.commit();
        assertEquals(70, account.current());
    }

    @Test
    void sharedAccountCannotPayBeyondItsRemainingBudget() {
        var account = new AbilityCpAccount(60);
        var firstTarget = account.debit(36);
        assertNotNull(firstTarget);
        firstTarget.commit();
        assertNull(account.debit(30));
        var secondTarget = account.debit(24);
        assertNotNull(secondTarget);
        secondTarget.commit();
        assertEquals(0, account.current());
        assertNull(account.debit(Double.NaN));
        assertNull(account.debit(-1));
    }
}
