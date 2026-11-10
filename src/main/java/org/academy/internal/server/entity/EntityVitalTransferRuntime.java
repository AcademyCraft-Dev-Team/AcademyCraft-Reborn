package org.academy.internal.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.EntityVitalTransfers;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class EntityVitalTransferRuntime {
    private static final ThreadLocal<ArrayDeque<Transfer>> PENDING = new ThreadLocal<>();
    private static final Map<MinecraftServer, Map<UUID, Retained>> RETAINED = new HashMap<>();
    private static final int MAX_RETAINED = 8192;

    private EntityVitalTransferRuntime() {}

    public static EntityVitalTransfers.Scope begin(LivingEntity subject, ServerLevel destination) {
        if (!(subject.level() instanceof ServerLevel source) || source.getServer() != destination.getServer()
                || !source.getServer().isSameThread()) throw new IllegalStateException("Transfer scope requires owning server thread");
        var transfers = PENDING.get();
        if (transfers == null) transfers = new ArrayDeque<>();
        for (var pending : transfers) {
            if (pending.subject.getUUID().equals(subject.getUUID())) throw new IllegalStateException("Entity transfer already in progress");
        }
        var transfer = new Transfer(subject, source, destination);
        var retained = RETAINED.computeIfAbsent(source.getServer(), ignored -> new HashMap<>());
        if ((transfer.health != null || !transfer.shields.isEmpty()) && !retained.containsKey(subject.getUUID())
                && retained.size() >= MAX_RETAINED) throw new IllegalStateException("Vital transfer retention budget exceeded");
        PENDING.set(transfers);
        transfers.push(transfer);
        return transfer;
    }

    /** Only migrated subjects retain their source-owned leases while their remote chunk is unloaded. */
    public static boolean retainedOnUnload(Entity subject) {
        return subject.getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK && retainLeaving(subject);
    }

    static boolean retainLeaving(Entity subject) {
        if (subject.level().isClientSide()) return false;
        var reason = subject.getRemovalReason();
        if (reason != null && reason != Entity.RemovalReason.UNLOADED_TO_CHUNK) return false;
        var entries = RETAINED.get(subject.level().getServer());
        var retained = entries == null ? null : entries.get(subject.getUUID());
        return retained != null && retained.subject == subject;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void reloaded(EntityJoinLevelEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof LivingEntity replacement)
                || !(event.getLevel() instanceof ServerLevel level)) return;
        var pending = PENDING.get();
        if (pending != null && pending.stream().anyMatch(transfer -> transfer.original.getUUID().equals(replacement.getUUID()))) return;
        var entries = RETAINED.get(level.getServer());
        var retained = entries == null ? null : entries.get(replacement.getUUID());
        if (retained == null || !retainedOnUnload(retained.subject) || retained.subject.level() != level) return;
        retained.previous = retained.subject;
        retained.bind(replacement);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var entries = RETAINED.get(event.getServer());
        if (entries == null) return;
        for (var retained : List.copyOf(entries.values())) {
            var subject = retained.subject;
            if (retained.previous != null) {
                if (!subject.isAddedToLevel() || subject.isRemoved()) retained.bind(retained.previous);
                retained.previous = null;
                subject = retained.subject;
            }
            long now = subject.level().getGameTime();
            boolean empty = retained.health == null || retained.health.prune(now);
            for (var state : retained.shields.values()) empty &= state.prune(now);
            if (subject.isRemoved() && !retainedOnUnload(subject)) {
                VitalSuppressionRuntime.clear(subject);
                ShieldSuppressionRuntime.clear(subject);
                entries.remove(subject.getUUID(), retained);
            } else if (empty) entries.remove(subject.getUUID(), retained);
        }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { RETAINED.remove(event.getServer()); }

    private static final class Retained {
        LivingEntity subject, previous;
        final VitalSuppressionState health;
        final Map<Identifier, VitalSuppressionState> shields;
        Retained(LivingEntity subject, VitalSuppressionState health, Map<Identifier, VitalSuppressionState> shields) {
            this.subject = subject;
            this.health = health;
            this.shields = shields;
        }
        void bind(LivingEntity replacement) {
            // Both instances use the same dimension clock. Unloaded time continues to count down.
            VitalSuppressionRuntime.bindTransfer(subject, replacement, health, 0);
            ShieldSuppressionRuntime.bindTransfer(subject, replacement, shields, 0);
            subject = replacement;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void join(EntityJoinLevelEvent event) {
        var transfers = PENDING.get();
        if (transfers == null || event.isCanceled() || !(event.getEntity() instanceof LivingEntity replacement)) return;
        for (var transfer : transfers) {
            if ((event.getLevel() == transfer.source || event.getLevel() == transfer.destination)
                    && replacement.getUUID().equals(transfer.subject.getUUID())) {
                transfer.bind(replacement);
                return;
            }
        }
    }

    private static final class Transfer implements EntityVitalTransfers.Scope {
        private LivingEntity subject;
        private final LivingEntity original;
        private final ServerLevel source, destination;
        private final VitalSuppressionState health;
        private final Map<Identifier, VitalSuppressionState> shields;
        private long clock;
        private boolean closed;

        Transfer(LivingEntity subject, ServerLevel source, ServerLevel destination) {
            this.subject = subject;
            original = subject;
            this.source = source;
            this.destination = destination;
            clock = source.getGameTime();
            health = VitalSuppressionRuntime.captureTransfer(subject);
            shields = ShieldSuppressionRuntime.captureTransfer(subject);
        }

        void bind(LivingEntity replacement) {
            long next = replacement.level().getGameTime();
            VitalSuppressionRuntime.bindTransfer(subject, replacement, health, next - clock);
            ShieldSuppressionRuntime.bindTransfer(subject, replacement, shields, next - clock);
            clock = next;
            subject = replacement;
        }

        @Override public void close() {
            if (closed) return;
            var transfers = PENDING.get();
            if (transfers == null || transfers.peek() != this) throw new IllegalStateException("Transfer scopes must close in order");
            try {
                if (source.getEntity(original.getUUID()) == original && !original.isRemoved()) bind(original);
                if ((health != null || !shields.isEmpty()) && subject.isAddedToLevel() && !subject.isRemoved()) {
                    RETAINED.computeIfAbsent(source.getServer(), ignored -> new HashMap<>()).put(subject.getUUID(),
                            new Retained(subject, health, shields));
                }
            } finally {
                closed = true;
                transfers.pop();
                if (transfers.isEmpty()) PENDING.remove();
            }
        }
    }
}
