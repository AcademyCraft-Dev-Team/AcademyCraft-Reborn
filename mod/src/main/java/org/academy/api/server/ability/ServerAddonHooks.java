package org.academy.api.server.ability;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.transfer.item.ItemResource;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToLongBiFunction;

public final class ServerAddonHooks {
    private static volatile @Nullable SpatialDestination spatialDestination;

    public interface SpatialDestination {
        @Nullable ToLongBiFunction<ItemResource, Long> resolve(ServerPlayer player);
    }

    public static synchronized void registerSpatialDestination(SpatialDestination destination) {
        if (spatialDestination != null) throw new IllegalStateException("Spatial destination already registered");
        spatialDestination = Objects.requireNonNull(destination);
    }

    public static @Nullable ToLongBiFunction<ItemResource, Long> spatialDestination(ServerPlayer player) {
        var destination = spatialDestination;
        return destination == null ? null : destination.resolve(player);
    }

    private static final List<BiPredicate<ServerLevel, BlockPos>> TEMPORAL_PROTECTIONS = new CopyOnWriteArrayList<>();

    public static void registerTemporalProtection(BiPredicate<ServerLevel, BlockPos> protection) {
        TEMPORAL_PROTECTIONS.add(Objects.requireNonNull(protection));
    }

    public static boolean protectsTemporalCell(ServerLevel level, BlockPos pos) {
        for (var protection : TEMPORAL_PROTECTIONS) if (protection.test(level, pos)) return true;
        return false;
    }

    private static final List<BiConsumer<ServerPlayer, Runnable>> CHUNK_OBSERVERS = new CopyOnWriteArrayList<>();
    private static final List<BiFunction<ServerPlayer, Packet<?>, Packet<?>>> OBSERVER_PACKETS = new CopyOnWriteArrayList<>();

    public static void registerChunkObserver(BiConsumer<ServerPlayer, Runnable> scope,
                                             BiFunction<ServerPlayer, Packet<?>, Packet<?>> filter) {
        CHUNK_OBSERVERS.add(Objects.requireNonNull(scope));
        OBSERVER_PACKETS.add(Objects.requireNonNull(filter));
    }

    public static void withChunkObserver(ServerPlayer player, Runnable send) {
        for (var observer : CHUNK_OBSERVERS) {
            var next = send;
            send = () -> observer.accept(player, next);
        }
        send.run();
    }

    public static Packet<?> observerPacket(ServerPlayer player, Packet<?> packet) {
        for (var filter : OBSERVER_PACKETS) packet = filter.apply(player, packet);
        return packet;
    }

    private static final List<Predicate<ServerPlayer>> FLIGHT_BLOCKERS = new CopyOnWriteArrayList<>();
    private static final List<Predicate<ServerPlayer>> WORLD_ACTION_BLOCKERS = new CopyOnWriteArrayList<>();
    private static final List<BiPredicate<Entity, Entity>> ALLY_PREDICATES = new CopyOnWriteArrayList<>();
    private static final List<BiPredicate<LivingEntity, DamageSource>> FRIENDLY_SKILL_DAMAGE_BLOCKERS =
            new CopyOnWriteArrayList<>();
    private static final List<Consumer<MinecraftServer>> SERVER_STOPPING_LISTENERS = new CopyOnWriteArrayList<>();

    private ServerAddonHooks() {
    }

    public static void registerFlightBlocker(Predicate<ServerPlayer> blocker) {
        FLIGHT_BLOCKERS.add(Objects.requireNonNull(blocker, "blocker"));
    }

    public static boolean blocksFlight(ServerPlayer player) {
        for (var blocker : FLIGHT_BLOCKERS) {
            if (blocker.test(player)) return true;
        }
        return false;
    }

    public static void registerWorldActionBlocker(Predicate<ServerPlayer> blocker) {
        WORLD_ACTION_BLOCKERS.add(Objects.requireNonNull(blocker, "blocker"));
    }

    public static boolean blocksPlayerWorldAction(ServerPlayer player) {
        for (var blocker : WORLD_ACTION_BLOCKERS) {
            if (blocker.test(player)) return true;
        }
        return false;
    }

    public static void registerAllyPredicate(BiPredicate<Entity, Entity> predicate) {
        ALLY_PREDICATES.add(Objects.requireNonNull(predicate, "predicate"));
    }

    public static boolean areAllied(Entity first, Entity second) {
        for (var predicate : ALLY_PREDICATES) {
            if (predicate.test(first, second)) return true;
        }
        return false;
    }

    public static void registerFriendlySkillDamageBlocker(BiPredicate<LivingEntity, DamageSource> blocker) {
        FRIENDLY_SKILL_DAMAGE_BLOCKERS.add(Objects.requireNonNull(blocker, "blocker"));
    }

    public static boolean blocksFriendlySkillDamage(LivingEntity target, DamageSource source) {
        for (var blocker : FRIENDLY_SKILL_DAMAGE_BLOCKERS) {
            if (blocker.test(target, source)) return true;
        }
        return false;
    }

    public static void registerServerStoppingListener(Consumer<MinecraftServer> listener) {
        SERVER_STOPPING_LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }

    public static void onServerStopping(MinecraftServer server) {
        for (var listener : SERVER_STOPPING_LISTENERS) {
            listener.accept(server);
        }
    }

    public static void clearForTests() {
        FLIGHT_BLOCKERS.clear();
        WORLD_ACTION_BLOCKERS.clear();
        ALLY_PREDICATES.clear();
        FRIENDLY_SKILL_DAMAGE_BLOCKERS.clear();
        SERVER_STOPPING_LISTENERS.clear();
    }
}
