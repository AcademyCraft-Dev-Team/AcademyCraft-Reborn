package org.academy.api.server.ability;

import org.jspecify.annotations.Nullable;

/** Server-thread resource ledger. Amounts are final costs, with discounts already applied. */
public interface AbilityResourceAccount {
    double current();
    double capacity();
    boolean tryConsume(double amount);
    double recover(double amount);

    /** A provisional debit. Rollback must restore only this payment, including during nested writes. */
    interface Debit {
        double amount();
        void commit();
        void rollback();
    }

    /** Accounts backed by occupations should override this with an exact reservation receipt. */
    default @Nullable Debit debit(double amount) {
        if (!Double.isFinite(amount) || amount < 0 || !tryConsume(amount)) return null;
        return new Debit() {
            private boolean completed;
            @Override public double amount() { return amount; }
            @Override public void commit() { completed = true; }
            @Override public void rollback() {
                if (completed) return;
                completed = true;
                recover(amount);
            }
        };
    }

    default double consumeUpTo(double amount) {
        if (!Double.isFinite(amount) || amount <= 0) return 0;
        var accepted = Math.min(amount, current());
        return tryConsume(accepted) ? accepted : 0;
    }
}
