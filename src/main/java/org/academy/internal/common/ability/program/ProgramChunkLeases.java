package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Server-thread only. Async scans produce data, never tickets or world mutations. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramChunkLeases {
    static final int PREPARE_TICKS = 100;
    static final int LEASE_TICKS = 200;
    static final int COOLDOWN_TICKS = 40;
    static final int RADIUS = 2; // Level 31: only the selected center becomes entity-ticking.
    static final TicketType TICKET = new TicketType(LEASE_TICKS + 1,
            TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE
                    | TicketType.FLAG_CAN_EXPIRE_IF_UNLOADED);
    private static final Map<Slot, Lease> ACTIVE = new HashMap<>();
    private static final Map<Slot, Integer> RELEASED = new HashMap<>();
    private static final Budget BUDGET = new Budget();

    private ProgramChunkLeases() {}

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        if (ProgramSpacePolicy.crossingSkill().isPresent()) {
            event.register(Registries.TICKET_TYPE, AcademyCraft.academy("phase_load_chunk"), () -> TICKET);
        }
    }

    static boolean prepare(ProgramVmContext vm, ProgramWorldPosition address) {
        var frame = vm.attachment(ProgramExecutionFrame.class).orElseThrow();
        if (frame.transaction().settlementMode() != ProgramActionTransaction.SettlementMode.SEQUENTIAL) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_UNAVAILABLE, "SEQUENTIAL_REQUIRED");
        }
        var player = (ServerPlayer) vm.targetResolver().orElseThrow().caster();
        var slot = locate(player, address);
        var key = "phase_load_chunk:" + vm.nodeId();
        var lease = vm.executorState(key).map(Lease.class::cast).orElse(null);
        if (lease == null) {
            lease = ACTIVE.get(slot);
            if (lease == null) {
                var requested = new Lease(slot, player, BlockPos.containing(address.x(), address.y(), address.z()));
                frame.stage(vm, requested::start);
                lease = requested;
            }
            vm.setExecutorState(key, lease);
        }
        if (lease.player != player || !lease.slot.equals(slot) || ACTIVE.get(slot) != lease || !lease.valid()) {
            vm.removeExecutorState(key);
            throw new ProgramActionFailure(lease.failure, "position", null);
        }
        if (!lease.ready) return false;
        vm.removeExecutorState(key);
        if (!lease.ticking()) throw ProgramProjection.unavailable();
        return true;
    }

    static Status status(ServerPlayer player, @Nullable ProgramWorldPosition address) {
        if (address == null) return new Status(false, "INVALID", 0);
        try {
            var slot = locate(player, address);
            var lease = ACTIVE.get(slot);
            if (lease == null && RELEASED.containsKey(slot)) return new Status(false, "COOLDOWN", 0);
            if (lease == null || lease.player != player || !lease.valid()) return new Status(false, "NONE", 0);
            if (lease.ready && lease.ticking()) return new Status(true, "READY", LEASE_TICKS - lease.age());
            return new Status(false, "PREPARING", LEASE_TICKS - lease.age());
        } catch (ProgramActionFailure denied) {
            return new Status(false, switch (denied.diagnostic()) {
                case PHASE_CHUNK_LOCKED -> "UNAUTHORIZED";
                case TARGET_PROTECTED -> "DENIED";
                default -> "INVALID";
            }, 0);
        }
    }

    private static Slot locate(ServerPlayer player, ProgramWorldPosition address) {
        if (!ProgramSpacePolicy.hasCrossed(player)) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.PHASE_CHUNK_LOCKED, null);
        }
        var level = player.level().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, address.dimension()));
        if (level == null) throw new ProgramActionFailure(ProgramVmDiagnostic.WORLD_UNAVAILABLE, "dimension", null);
        var pos = BlockPos.containing(address.x(), address.y(), address.z());
        if (!permitted(level, player, pos)) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_PROTECTED, "position", null);
        }
        return new Slot(player.getUUID(), level, ChunkPos.containing(pos));
    }

    private static boolean permitted(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return player.mayBuild() && level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player, pos);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (!RELEASED.isEmpty()) RELEASED.values().removeIf(end -> event.getServer().getTickCount() - end >= COOLDOWN_TICKS);
        if (!ACTIVE.isEmpty()) List.copyOf(ACTIVE.values()).forEach(Lease::advance);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            for (var lease : List.copyOf(ACTIVE.values())) if (lease.player == player) lease.close();
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent ignored) {
        List.copyOf(ACTIVE.values()).forEach(Lease::close);
        RELEASED.clear();
        BUDGET.recent.clear();
    }

    record Status(boolean ready, String reason, int ticks) {}
    private record Slot(UUID owner, ServerLevel level, ChunkPos chunk) {}

    static final class Budget {
        private final Map<UUID, Integer> recent = new HashMap<>();

        boolean take(UUID player, int now, long own, int total) {
            recent.values().removeIf(start -> now - start >= 20);
            if (own >= 2 || total >= 8 || recent.size() >= 4 || recent.containsKey(player)) return false;
            recent.put(player, now);
            return true;
        }
    }

    private static final class Lease {
        final Slot slot;
        final ServerPlayer player;
        final BlockPos pos;
        final int started;
        CompletableFuture<Boolean> scan = CompletableFuture.completedFuture(false);
        boolean ticketed, ready;
        ProgramVmDiagnostic failure = ProgramVmDiagnostic.ACTION_BINDING_STALE;

        Lease(Slot slot, ServerPlayer player, BlockPos pos) {
            this.slot = slot;
            this.player = player;
            this.pos = pos;
            started = slot.level.getServer().getTickCount();
        }

        ProgramActionTransaction.Undo start() {
            if (RELEASED.containsKey(slot)) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.PHASE_CHUNK_COOLDOWN, "position", null);
            }
            var own = ACTIVE.keySet().stream().filter(key -> key.owner.equals(slot.owner)).count();
            if (!BUDGET.take(slot.owner, started, own, ACTIVE.size())) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.PHASE_CHUNK_LIMIT, null);
            }
            scan = ProgramChunkPreflight.generated(slot.level, slot.chunk, RADIUS);
            ACTIVE.put(slot, this);
            return this::close;
        }

        int age() { return slot.level.getServer().getTickCount() - started; }

        boolean valid() {
            var server = slot.level.getServer();
            return age() < LEASE_TICKS && server.getLevel(slot.level.dimension()) == slot.level
                    && server.getPlayerList().getPlayer(slot.owner) == player && ProgramSpacePolicy.hasCrossed(player)
                    && permitted(slot.level, player, pos);
        }

        boolean ticking() {
            return slot.level.getChunkSource().getChunkNow(slot.chunk.x(), slot.chunk.z()) != null
                    && slot.level.areEntitiesActuallyLoadedAndTicking(slot.chunk)
                    && slot.level.isPositionEntityTicking(pos)
                    && slot.level.isPositionTickingWithEntitiesLoaded(slot.chunk.pack());
        }

        void advance() {
            if (!valid() || !ready && age() >= PREPARE_TICKS) {
                if (!ready && age() >= PREPARE_TICKS) failure = ProgramVmDiagnostic.PHASE_CHUNK_TIMEOUT;
                close();
                return;
            }
            if (!ticketed) {
                if (!scan.isDone()) return;
                if (scan.isCompletedExceptionally() || !scan.getNow(false)) {
                    failure = scan.isCompletedExceptionally() ? ProgramVmDiagnostic.PHASE_CHUNK_SCAN_FAILED
                            : ProgramVmDiagnostic.PHASE_CHUNK_NOT_GENERATED;
                    close();
                    return;
                }
                slot.level.getChunkSource().addTicketWithRadius(TICKET, slot.chunk, RADIUS);
                ticketed = true;
            }
            if (ticking()) ready = true;
            else if (ready) close();
        }

        void close() {
            if (!ACTIVE.remove(slot, this)) return;
            scan.cancel(false);
            if (ticketed) RELEASED.put(slot, slot.level.getServer().getTickCount());
            // Vanilla merges equal type/level tickets, so the last owner must perform the removal.
            if (ticketed && ACTIVE.values().stream().noneMatch(other -> other.ticketed
                    && other.slot.level == slot.level && other.slot.chunk.equals(slot.chunk))) {
                slot.level.getChunkSource().removeTicketWithRadius(TICKET, slot.chunk, RADIUS);
            }
        }
    }
}
