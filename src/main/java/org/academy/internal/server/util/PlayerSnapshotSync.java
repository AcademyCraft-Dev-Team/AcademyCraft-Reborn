package org.academy.internal.server.util;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

public final class PlayerSnapshotSync<T> {
    private static final int REFRESH_TICKS = 600;
    private final Map<UUID, Sent<T>> sent = new HashMap<>();
    private final BiPredicate<T, T> sameState;

    public PlayerSnapshotSync(BiPredicate<T, T> sameState) {
        this.sameState = sameState;
    }

    public void sync(UUID player, long tick, T snapshot, boolean force, Consumer<T> send) {
        var last = sent.get(player);
        if (!force && last != null && tick >= last.tick && tick - last.tick < REFRESH_TICKS
                && sameState.test(last.snapshot, snapshot)) return;
        send.accept(snapshot);
        sent.put(player, new Sent<>(tick, snapshot));
    }

    public void remove(UUID player) {
        sent.remove(player);
    }

    public void clear() {
        sent.clear();
    }

    private record Sent<T>(long tick, T snapshot) {
    }
}
