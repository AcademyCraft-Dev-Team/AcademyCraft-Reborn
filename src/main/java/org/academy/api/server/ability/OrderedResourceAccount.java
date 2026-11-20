package org.academy.api.server.ability;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Ordered MP sources with all-or-nothing debits and source-specific rollback receipts. */
public final class OrderedResourceAccount implements AbilityResourceAccount {
    private static final double EPSILON = 1.0e-4;
    private final Supplier<List<AbilityResourceAccount>> sources;
    private final AbilityResourceAccount recoveryTarget;

    public OrderedResourceAccount(Supplier<List<AbilityResourceAccount>> sources, AbilityResourceAccount recoveryTarget) {
        this.sources = sources;
        this.recoveryTarget = recoveryTarget;
    }

    @Override public double current() {
        return sources.get().stream().mapToDouble(AbilityResourceAccount::current).sum();
    }

    @Override public double capacity() {
        return sources.get().stream().mapToDouble(AbilityResourceAccount::capacity).sum();
    }

    @Override public double recover(double amount) {
        if (!Double.isFinite(amount) || amount <= 0) return 0;
        return recoveryTarget.recover(amount);
    }

    @Override public boolean tryConsume(double amount) {
        var payment = debit(amount);
        if (payment == null) return false;
        payment.commit();
        return true;
    }

    @Override public @Nullable Debit debit(double amount) {
        if (!Double.isFinite(amount) || amount < 0) return null;
        var accounts = List.copyOf(sources.get());
        if (accounts.stream().mapToDouble(AbilityResourceAccount::current).sum() + EPSILON < amount) return null;
        var payments = new ArrayList<Debit>();
        double remaining = amount;
        for (var account : accounts) {
            double take = Math.min(remaining, Math.max(0, account.current()));
            if (take <= 0) continue;
            var payment = account.debit(take);
            if (payment == null) {
                rollback(payments);
                return null;
            }
            payments.add(payment);
            remaining -= take;
        }
        if (remaining > EPSILON) {
            rollback(payments);
            return null;
        }
        return new Debit() {
            private boolean completed;
            @Override public double amount() { return amount; }
            @Override public void commit() {
                if (completed) return;
                completed = true;
                payments.forEach(Debit::commit);
            }
            @Override public void rollback() {
                if (completed) return;
                completed = true;
                OrderedResourceAccount.rollback(payments);
            }
        };
    }

    private static void rollback(List<Debit> payments) {
        for (int index = payments.size() - 1; index >= 0; index--) payments.get(index).rollback();
    }
}
