package org.academy.api.server.ability;

import org.jspecify.annotations.Nullable;

public interface AbilityResourceAccount {
    double current();

    double capacity();

    boolean tryConsume(double amount);

    double recover(double amount);

    default @Nullable Debit debit(double amount) {
        if (!Double.isFinite(amount) || amount < 0 || !tryConsume(amount)) return null;
        return new Debit() {
            private boolean completed;

            @Override
            public double amount() {
                return amount;
            }

            @Override
            public void commit() {
                completed = true;
            }

            @Override
            public void rollback() {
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

    interface Debit {
        double amount();

        void commit();

        void rollback();
    }
}
