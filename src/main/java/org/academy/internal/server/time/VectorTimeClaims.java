package org.academy.internal.server.time;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Server-local admission, shared across casters. A pause can mask a rate without replacing its lease. */
final class VectorTimeClaims {
    private static final int PROTECTION_TICKS = 60;
    private final Set<UUID> paused = new HashSet<>();
    private final Set<UUID> scaled = new HashSet<>();
    private final Map<UUID, Integer> released = new HashMap<>();

    boolean available(UUID id, boolean hard, int now) {
        if (paused.contains(id)) return false;
        if (!hard) return !scaled.contains(id);
        var last = released.get(id);
        return last == null || now - last >= PROTECTION_TICKS;
    }

    Claim acquire(UUID id, boolean hard, int now) {
        if (!available(id, hard, now)) throw new IllegalStateException("Target already under temporal control");
        (hard ? paused : scaled).add(id);
        return new Claim(id, hard);
    }

    /** Reserve during movement callbacks, but only a committed displacement earns protection. */
    boolean instant(UUID id, int now, BooleanSupplier movement) {
        if (!available(id, true, now)) return false;
        paused.add(id);
        try {
            if (!movement.getAsBoolean()) return false;
            released.put(id, now);
            return true;
        } finally {
            paused.remove(id);
        }
    }

    void prune(int now) {
        released.values().removeIf(tick -> now - tick >= PROTECTION_TICKS);
    }

    final class Claim {
        private final UUID id;
        private final boolean hard;
        private boolean closed;

        private Claim(UUID id, boolean hard) {
            this.id = id;
            this.hard = hard;
        }

        void release(int now) {
            if (closed) return;
            closed = true;
            (hard ? paused : scaled).remove(id);
            if (hard) released.put(id, now);
        }
    }
}
