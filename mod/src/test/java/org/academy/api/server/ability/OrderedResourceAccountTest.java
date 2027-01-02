package org.academy.api.server.ability;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrderedResourceAccountTest {
    @Test
    void drainsSourcesInOrderAndSpansMoreThanOneReservoir() {
        var personal = new Pool(3, 10);
        var first = new Pool(20, 1024);
        var second = new Pool(30, 1024);
        var account = new OrderedResourceAccount(() -> List.of(personal, first, second), personal);
        assertTrue(account.tryConsume(35));
        assertEquals(0, personal.value);
        assertEquals(0, first.value);
        assertEquals(18, second.value);
        assertEquals(18, account.current());
        assertEquals(2058, account.capacity());
    }

    @Test
    void insufficientResourcesLeaveAllSourcesIntact() {
        var personal = new Pool(3, 10);
        var store = new Pool(20, 1024);
        var account = new OrderedResourceAccount(() -> List.of(personal, store), personal);
        assertFalse(account.tryConsume(24));
        assertFalse(account.tryConsume(-1));
        assertFalse(account.tryConsume(Double.NaN));
        assertEquals(3, personal.value);
        assertEquals(20, store.value);
    }

    @Test
    void laterDebitFailureRollsBackEarlierPayments() {
        var personal = new Pool(3, 10);
        var store = new Pool(20, 1024);
        store.reject = true;
        var account = new OrderedResourceAccount(() -> List.of(personal, store), personal);
        assertFalse(account.tryConsume(10));
        assertEquals(3, personal.value);
        assertEquals(20, store.value);
    }

    @Test
    void rollbackRestoresTheDebitedSourcesAndPreservesNestedSpends() {
        var personal = new Pool(3, 10);
        var store = new Pool(20, 1024);
        var account = new OrderedResourceAccount(() -> List.of(personal, store), personal);
        var payment = account.debit(10);
        assertNotNull(payment);
        store.tryConsume(2);
        payment.rollback();
        payment.rollback();
        assertEquals(3, personal.value);
        assertEquals(18, store.value);
    }

    @Test
    void committedPaymentsStaySpentAndRecoveryUsesThePersonalPool() {
        var personal = new Pool(3, 10);
        var store = new Pool(20, 1024);
        var account = new OrderedResourceAccount(() -> List.of(personal, store), personal);
        var payment = account.debit(10);
        assertNotNull(payment);
        payment.commit();
        payment.rollback();
        assertEquals(13, store.value);
        assertEquals(0, account.recover(-1));
        assertEquals(0, account.recover(Double.NaN));
        assertEquals(10, account.recover(100));
        assertEquals(10, personal.value);
        assertEquals(13, store.value);
    }

    private static final class Pool implements AbilityResourceAccount {
        final double maximum;
        double value;
        boolean reject;

        Pool(double value, double maximum) {
            this.value = value;
            this.maximum = maximum;
        }

        @Override
        public double current() {
            return value;
        }

        @Override
        public double capacity() {
            return maximum;
        }

        @Override
        public boolean tryConsume(double amount) {
            if (reject || amount > value) return false;
            value -= amount;
            return true;
        }

        @Override
        public double recover(double amount) {
            double recovered = Math.min(amount, maximum - value);
            value += recovered;
            return recovered;
        }
    }
}
