package org.academy.internal.common.ability.program;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

public final class ProgramOrientationControl implements AutoCloseable {
    private static final int MAX_PENDING = 256;
    private final Map<UUID, Receipt> pending = new HashMap<>();

    private record Receipt(UUID token, BooleanSupplier authorized, Runnable cancel) {}

    public boolean track(UUID operation, UUID token, BooleanSupplier authorized, Runnable cancel) {
        Objects.requireNonNull(operation);
        var receipt = new Receipt(Objects.requireNonNull(token), Objects.requireNonNull(authorized), Objects.requireNonNull(cancel));
        if (pending.size() >= MAX_PENDING || !authorized.getAsBoolean()) return false;
        return pending.putIfAbsent(operation, receipt) == null;
    }

    public boolean active(UUID operation, UUID token) {
        var receipt = pending.get(operation);
        if (receipt == null || !receipt.token().equals(token)) return false;
        if (receipt.authorized().getAsBoolean()) return true;
        stop(operation, receipt);
        return false;
    }

    public void complete(UUID operation, UUID token) {
        if (active(operation, token)) pending.remove(operation);
    }

    public void cancel(UUID token) {
        for (var entry : List.copyOf(pending.entrySet())) {
            if (entry.getValue().token().equals(token)) stop(entry.getKey(), entry.getValue());
        }
    }

    private void stop(UUID operation, Receipt receipt) {
        if (pending.remove(operation, receipt)) receipt.cancel().run();
    }

    @Override
    public void close() {
        for (var entry : List.copyOf(pending.entrySet())) stop(entry.getKey(), entry.getValue());
    }
}
