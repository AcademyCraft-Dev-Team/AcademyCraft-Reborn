package org.academy.addon.common.event;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

@EventBusSubscriber
public final class CombatCooldowns {
    private static final Map<ServerLevel, CombatCooldowns> LEVELS = new WeakHashMap<>();
    private final Deadlines<Pair> corrosion = new Deadlines<>(20);
    private final Deadlines<UUID> gamma = new Deadlines<>(100);
    private final Deadlines<Pair> wings = new Deadlines<>(10);
    private CombatCooldowns() {
    }

    private static CombatCooldowns of(ServerPlayer player) {
        return LEVELS.computeIfAbsent(player.serverLevel(), unused -> new CombatCooldowns());
    }

    static boolean corrode(ServerPlayer player, UUID attacker) {
        return of(player).corrosion.acquire(new Pair(player.getUUID(), attacker), player.serverLevel().getGameTime());
    }

    static boolean gamma(ServerPlayer player) {
        return of(player).gamma.acquire(player.getUUID(), player.serverLevel().getGameTime());
    }

    public static boolean strike(ServerPlayer player, UUID target) {
        return of(player).wings.acquire(new Pair(player.getUUID(), target), player.serverLevel().getGameTime());
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var state = LEVELS.get(level);
        if (state == null) return;
        var now = level.getGameTime();
        state.corrosion.advance(now);
        state.gamma.advance(now);
        state.wings.advance(now);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var id = player.getUUID();
        for (var entry : LEVELS.entrySet()) {
            if (entry.getKey().getServer() != player.serverLevel().getServer()) continue;
            var state = entry.getValue();
            state.corrosion.remove(pair -> pair.involves(id));
            state.gamma.remove(id::equals);
            state.wings.remove(pair -> pair.involves(id));
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        LEVELS.keySet().removeIf(level -> level.getServer() == event.getServer());
    }

    private record Pair(UUID actor, UUID target) {
        boolean involves(UUID id) {
            return actor.equals(id) || target.equals(id);
        }
    }

    static final class Deadlines<K> {
        private final LinkedHashMap<K, Long> entries = new LinkedHashMap<>();
        private final int duration;
        private long last = Long.MIN_VALUE;

        Deadlines(int duration) {
            this.duration = duration;
        }

        boolean acquire(K key, long now) {
            advance(now);
            return entries.putIfAbsent(key, now + duration) == null;
        }

        void advance(long now) {
            if (now < last) entries.clear();
            last = now;
            while (!entries.isEmpty() && entries.firstEntry().getValue() <= now) entries.pollFirstEntry();
        }

        void remove(Predicate<K> expired) {
            entries.keySet().removeIf(expired);
        }

        int size() {
            return entries.size();
        }
    }
}
