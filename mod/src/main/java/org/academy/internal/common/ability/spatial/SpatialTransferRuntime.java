package org.academy.internal.common.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.ability.spatial.BlockSpatialTransfers;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.academy.internal.common.ability.teleport.chunk.ChunkTicketLeaseManager;
import org.jspecify.annotations.Nullable;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.academy.api.server.ability.spatial.SpatialTransferOperations.*;

@EventBusSubscriber
public final class SpatialTransferRuntime {
    private static final Map<LivingEntity, Operation> ACTIVE = new IdentityHashMap<>();

    private SpatialTransferRuntime() {
    }

    public static @Nullable Handle prepare(LivingEntity caster, Request request, Authority authority) {
        return prepare(caster, request, authority, false);
    }

    public static @Nullable Handle prepare(LivingEntity caster, Request request, Authority authority, boolean residentOnly) {
        if (!(caster.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            throw new IllegalStateException("Spatial operations require the owning server thread");
        }
        if (ACTIVE.containsKey(caster) || !caster.isAlive() || caster.isRemoved() || caster.isSpectator()
                || !authority.authorized().getAsBoolean()
                || ACTIVE.values().stream().filter(operation -> operation.server == level.getServer()).count() >= 8)
            return null;
        var source = level.getServer().getLevel(request.source().dimension());
        var destination = level.getServer().getLevel(request.destination().dimension());
        if (source == null || destination == null
                || request.followCasterDestination() && destination != level) return null;
        if (invalidAddress(source, request.source().position()) || invalidAddress(destination, request.destination().position()))
            return null;
        if (request.blocks().stream().anyMatch(position -> !source.getWorldBorder().isWithinBounds(position)
                || position.getY() < source.getMinBuildHeight() || position.getY() >= (source.getMaxBuildHeight() - 1))) return null;
        if (request.kind() == Kind.BLOCKS && exceedsSpan(request.blocks(), authority.maximumBlockSpan())) return null;
        if (residentOnly && Operation.hasUnloadedEndpoint(request, source, destination)) return null;
        var fee = authority.charge().debit(20, 5);
        if (fee == null) return null;
        var operation = new Operation(caster, request, authority, fee, source, destination, residentOnly);
        ACTIVE.put(caster, operation);
        operation.startLoading();
        operation.notifyChange();
        return operation;
    }

    public static @Nullable Handle current(LivingEntity caster) {
        return ACTIVE.get(caster);
    }

    private static boolean invalidAddress(ServerLevel level, Vec3 position) {
        return !(Math.abs(position.x) <= 30_000_000 && Math.abs(position.z) <= 30_000_000
                && position.y >= level.getMinBuildHeight() && position.y < (level.getMaxBuildHeight() - 1)
                && level.getWorldBorder().isWithinBounds(BlockPos.containing(position)));
    }

    private static boolean exceedsSpan(List<BlockPos> positions, int span) {
        if (positions.isEmpty() || positions.size() > span * span * span) return true;
        var minimum = BlockTransferRuntime.minimum(positions);
        return positions.stream().anyMatch(position -> position.getX() - minimum.getX() >= span
                || position.getY() - minimum.getY() >= span || position.getZ() - minimum.getZ() >= span);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        for (var operation : List.copyOf(ACTIVE.values())) {
            if (operation.server != event.getServer()) continue;
            try {
                operation.tick();
            } catch (RuntimeException failure) {
                AcademyCraft.LOGGER.error("Spatial operation {} failed", operation.id, failure);
                operation.finish(Status.FAILED, "server_error", true);
            }
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        for (var operation : List.copyOf(ACTIVE.values())) {
            if (operation.server == event.getServer()) operation.finish(Status.CANCELLED, "server_stopping", true);
        }
    }

    private static final class Operation implements Handle {
        private final UUID id = UUID.randomUUID();
        private final LivingEntity caster;
        private final MinecraftServer server;
        private final ServerLevel casterLevel, source, destination;
        private final Vec3 casterOrigin;
        private final Request request;
        private final Authority authority;
        private final AbilityResourceAccount.Debit fee;
        private final boolean residentOnly;
        private Status status = Status.LOADING;
        private String detail = "loading";
        private @Nullable CompletableFuture<Void> loaded;
        private List<BlockPos> destinationRegion = List.of();
        private @Nullable Preview preview;
        private @Nullable LivingEntity entity;
        private @Nullable Vec3 pinned;
        private BlockSpatialTransfers.@Nullable Preview blockPlan;
        private long lockStarted;
        private long deadline;
        private boolean terminal;
        private boolean committing;
        private boolean relocating;
        private boolean cooperativeTarget;

        Operation(LivingEntity caster, Request request, Authority authority, AbilityResourceAccount.Debit fee,
                  ServerLevel source, ServerLevel destination, boolean residentOnly) {
            this.residentOnly = residentOnly;
            this.caster = caster;
            server = source.getServer();
            casterLevel = (ServerLevel) caster.level();
            casterOrigin = caster.position();
            this.request = request;
            this.authority = authority;
            this.fee = fee;
            this.source = source;
            this.destination = destination;
            var started = server.overworld().getGameTime();
            deadline = started + 100;
        }

        private static boolean hasUnloadedEndpoint(Request request, ServerLevel source, ServerLevel destination) {
            var from = request.kind() == Kind.BLOCKS ? blockRegion(request.blocks()) : region(request.source().position());
            return missingChunks(source, from) || missingChunks(destination, region(request.destination().position()));
        }

        private static List<BlockPos> region(Vec3 position) {
            var center = BlockPos.containing(position);
            return List.of(center.offset(-4, 0, -4), center.offset(4, 0, 4));
        }

        private static List<BlockPos> blockRegion(List<BlockPos> blocks) {
            var minimum = BlockTransferRuntime.minimum(blocks);
            int maxX = blocks.stream().mapToInt(BlockPos::getX).max().orElseThrow();
            int maxZ = blocks.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
            return List.of(minimum.offset(-1, 0, -1), new BlockPos(maxX + 1, minimum.getY(), maxZ + 1));
        }

        private static boolean missingChunks(ServerLevel level, List<BlockPos> region) {
            var minimum = region.getFirst();
            var maximum = region.getLast();
            for (int x = minimum.getX() >> 4; x <= maximum.getX() >> 4; x++) {
                for (int z = minimum.getZ() >> 4; z <= maximum.getZ() >> 4; z++) {
                    if (level.getChunkSource().getChunkNow(x, z) == null) return true;
                }
            }
            return false;
        }

        private static boolean differentChunks(List<BlockPos> first, List<BlockPos> second) {
            return (first.getFirst().getX() >> 4) != (second.getFirst().getX() >> 4)
                    || (first.getFirst().getZ() >> 4) != (second.getFirst().getZ() >> 4)
                    || (first.getLast().getX() >> 4) != (second.getLast().getX() >> 4)
                    || (first.getLast().getZ() >> 4) != (second.getLast().getZ() >> 4);
        }

        private static boolean hasUnloadedEntities(ServerLevel level, List<BlockPos> region) {
            var minimum = region.getFirst();
            var maximum = region.getLast();
            for (int x = minimum.getX() >> 4; x <= maximum.getX() >> 4; x++) {
                for (int z = minimum.getZ() >> 4; z <= maximum.getZ() >> 4; z++) {
                    if (!level.areEntitiesLoaded(ChunkPos.asLong(x, z))) return true;
                }
            }
            return false;
        }

        @Override
        public UUID id() {
            return id;
        }

        @Override
        public Status status() {
            return status;
        }

        @Override
        public String detail() {
            return detail;
        }

        @Override
        public @Nullable Preview preview() {
            return preview;
        }

        @Override
        public int remainingTicks() {
            return preview == null ? 0 : Math.max(0, preview.quote().preparationTicks() - (int) (server.overworld().getGameTime() - lockStarted));
        }

        void startLoading() {
            try {
                var sourcePositions = request.kind() == Kind.BLOCKS ? blockRegion(request.blocks()) : region(request.source().position());
                destinationRegion = region(request.destination().position());
                loaded = CompletableFuture.allOf(load(source, sourcePositions, "source"), load(destination, destinationRegion, "destination"));
            } catch (RuntimeException failure) {
                loaded = CompletableFuture.failedFuture(failure);
            }
        }

        private CompletableFuture<Void> load(ServerLevel level, List<BlockPos> positions, String endpoint) {
            var min = BlockTransferRuntime.minimum(positions);
            int maxX = positions.stream().mapToInt(BlockPos::getX).max().orElseThrow();
            int maxZ = positions.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
            int x0 = min.getX() >> 4, z0 = min.getZ() >> 4, x1 = maxX >> 4, z1 = maxZ >> 4;
            long count = (long) (x1 - x0 + 1) * (z1 - z0 + 1);
            if (count > 4 || count < 1) throw new IllegalArgumentException("Spatial chunk budget");
            if (residentOnly) {
                if (missingChunks(level, positions)) throw new IllegalStateException("Spatial endpoint unloaded");
                return CompletableFuture.completedFuture(null);
            }
            return ChunkTicketLeaseManager.acquireSpatialAndLoad(level, owner(endpoint),
                    new ChunkLeapRegion(level.dimension(), x0, z0, x1 - x0 + 1, z1 - z0 + 1));
        }

        private String owner(String endpoint) {
            return "zero_dimension_" + id + "_" + endpoint;
        }

        void tick() {
            if (terminal || committing) return;
            if (unauthorized()) {
                finish(Status.CANCELLED, "cast_interrupted", false);
                return;
            }
            if (server.overworld().getGameTime() >= deadline) {
                finish(Status.CANCELLED, "expired", status == Status.LOADING);
                return;
            }
            if (status == Status.LOADING && Objects.requireNonNull(loaded).isDone()) {
                if (loaded.isCompletedExceptionally() || loaded.isCancelled()) {
                    finish(Status.FAILED, "load_failed", true);
                    return;
                }
                if (invalidAddress(destination, arrival().position())) {
                    finish(Status.CANCELLED, "blocked", false);
                    return;
                }
                if (differentChunks(destinationRegion, region(arrival().position()))) {
                    destinationRegion = region(arrival().position());
                    loaded = load(destination, destinationRegion, "destination");
                    return;
                }
                var sourceRegion = request.kind() == Kind.BLOCKS ? blockRegion(request.blocks()) : region(request.source().position());
                if (hasUnloadedEntities(source, sourceRegion) || hasUnloadedEntities(destination, region(arrival().position())))
                    return;
                if (relocating) {
                    relocating = false;
                    status = Status.CHARGING;
                    detail = "charging";
                    refreshArrival();
                    notifyChange();
                } else initialize();
            }
            if (status == Status.CHARGING || status == Status.READY) {
                if (entity != null && targetInvalid(entity)) {
                    finish(Status.CANCELLED, "target_left", false);
                    return;
                }
                if (request.followCasterDestination()
                        && !arrival().position().equals(Objects.requireNonNull(preview).destination().position())
                        && server.getTickCount() % 2 == 0) {
                    refreshArrival();
                    notifyChange();
                }
                if (request.followCasterDestination() && (differentChunks(destinationRegion, region(arrival().position()))
                        || missingChunks(destination, region(arrival().position())))) {
                    if (invalidAddress(destination, arrival().position())) {
                        finish(Status.CANCELLED, "blocked", false);
                        return;
                    }
                    destinationRegion = region(arrival().position());
                    loaded = load(destination, destinationRegion, "destination");
                    relocating = true;
                    status = Status.LOADING;
                    detail = "loading";
                    notifyChange();
                    return;
                }
                if (status == Status.CHARGING && remainingTicks() == 0) {
                    status = Status.READY;
                    detail = "ready";
                    notifyChange();
                }
            }
        }

        private boolean unauthorized() {
            return !caster.isAlive() || caster.isRemoved() || caster.isSpectator() || caster.level() != casterLevel
                    || (caster instanceof ServerPlayer player && player.hasDisconnected())
                    || (residentOnly && hasUnloadedEndpoint(request, source, destination))
                    || !authority.authorized().getAsBoolean();
        }

        private EntitySpatialTransfers.Address arrival() {
            return request.followCasterDestination()
                    ? new EntitySpatialTransfers.Address(destination.dimension(), request.destination().position().add(caster.position().subtract(casterOrigin)))
                    : request.destination();
        }

        private void refreshArrival() {
            var next = arrival();
            var current = Objects.requireNonNull(preview);
            var offset = BlockPos.containing(next.position()).subtract(BlockPos.containing(current.destination().position()));
            preview = new Preview(current.source(), next, current.target(), current.candidates(), current.sourceBlocks(),
                    current.destinationBlocks().stream().map(position -> position.offset(offset)).toList(), current.quote());
        }

        private void initialize() {
            if (request.kind() == Kind.BLOCKS) {
                prepareBlocks();
                return;
            }
            var point = request.source().position();
            var candidates = new ArrayList<>(source.getEntitiesOfClass(LivingEntity.class,
                    new AABB(point.add(-2, -2, -2), point.add(2, 2, 2)), candidate -> candidate.isAlive()
                            && !candidate.isRemoved() && candidate.position().distanceToSqr(point) <= 4
                            && authority.targets().test(candidate)
                            && (request.target() == null || candidate.getUUID().equals(request.target()))));
            candidates.sort(Comparator.comparingDouble(candidate -> candidate.position().distanceToSqr(point)));
            if (candidates.size() > 16) candidates.subList(16, candidates.size()).clear();
            if (request.target() != null) {
                var selected = candidates.stream().filter(candidate -> candidate.getUUID().equals(request.target())).findFirst().orElse(null);
                if (selected == null) {
                    finish(Status.CANCELLED, "target_left", false);
                    return;
                }
                choose(selected);
            } else if (candidates.size() == 1) choose(candidates.getFirst());
            else if (candidates.isEmpty()) finish(Status.CANCELLED, "source_empty", false);
            else {
                preview = new Preview(request.source(), arrival(), null, candidates.stream()
                        .map(candidate -> new Candidate(candidate.getUUID(), candidate.getDisplayName().getString(64) + " · "
                                + String.format(Locale.ROOT, "%.1f, %.1f, %.1f", candidate.getX(), candidate.getY(), candidate.getZ())
                                + " · " + candidate.getUUID().toString().substring(0, 8))).toList(),
                        List.of(), List.of(), quote(Kind.ENTITY, 1, source != destination, false, request.fetch()));
                status = Status.SELECTING;
                deadline = server.overworld().getGameTime() + 300;
                detail = "select_target";
                notifyChange();
            }
        }

        @Override
        public boolean select(UUID target) {
            requireThread();
            if (terminal || status != Status.SELECTING || unauthorized() || preview == null
                    || preview.candidates().stream().noneMatch(candidate -> candidate.id().equals(target)))
                return false;
            var selected = source.getEntity(target);
            if (!(selected instanceof LivingEntity living) || !living.isAlive() || living.isRemoved()
                    || living.position().distanceToSqr(request.source().position()) > 4
                    || !authority.targets().test(living)) {
                finish(Status.CANCELLED, "target_left", false);
                return false;
            }
            choose(living);
            return true;
        }

        private void choose(LivingEntity selected) {
            entity = selected;
            pinned = selected.position();
            cooperativeTarget = authority.cooperative().test(entity);
            var quote = quote(Kind.ENTITY, 1, source != destination,
                    entity instanceof Player && !cooperativeTarget, request.fetch());
            preview = new Preview(new EntitySpatialTransfers.Address(source.dimension(), pinned), arrival(), entity.getUUID(),
                    List.of(), List.of(), List.of(), quote);
            if (entity instanceof ServerPlayer player && player != caster) {
                player.displayClientMessage(Component.translatable("message.academy.zero_transfer.targeted"), true);
            }
            beginCharge();
        }

        private void prepareBlocks() {
            var prepared = BlockSpatialTransfers.prepare(caster, new BlockSpatialTransfers.Request(source.dimension(), request.blocks(),
                    destination.dimension(), BlockPos.containing(arrival().position()), request.rotation()), authority.blocks());
            if (prepared.status() != BlockSpatialTransfers.Status.READY) {
                finish(Status.FAILED, prepared.detail(), prepared.status() == BlockSpatialTransfers.Status.UNAVAILABLE);
                return;
            }
            blockPlan = Objects.requireNonNull(prepared.preview());
            if (exceedsSpan(blockPlan.sources(), authority.maximumBlockSpan())) {
                finish(Status.CANCELLED, "selection_span", false);
                return;
            }
            var quote = quote(Kind.BLOCKS, blockPlan.count(), source != destination, false, request.fetch());
            preview = new Preview(request.source(), arrival(), null, List.of(), blockPlan.sources(), blockPlan.destinations(), quote);
            beginCharge();
        }

        private void beginCharge() {
            lockStarted = server.overworld().getGameTime();
            deadline = lockStarted + 100;
            status = Status.CHARGING;
            detail = "charging";
            notifyChange();
        }

        private boolean targetInvalid(LivingEntity entity) {
            if (!entity.isAlive() || entity.isRemoved() || entity.level() != source || !authority.targets().test(entity))
                return true;
            if (authority.cooperative().test(entity) != cooperativeTarget) return true;
            if (request.trackLocalTarget()) {
                if (source != casterLevel || caster.getEyePosition().distanceToSqr(entity.getBoundingBox().getCenter()) > 32 * 32)
                    return true;
                var end = WorldBlockTargets.clip(source, caster, caster.getEyePosition(), entity.getBoundingBox().getCenter(), ClipContext.Block.COLLIDER);
                return end.hit() && !(end.position().distanceToSqr(entity.getBoundingBox().getCenter()) < .01);
            }
            return !(entity.position().distanceToSqr(Objects.requireNonNull(pinned)) <= 1);
        }

        @Override
        public boolean commit() {
            requireThread();
            if (terminal || committing) return false;
            if (status != Status.READY) {
                cancel();
                return false;
            }
            if (unauthorized() || entity != null && targetInvalid(entity)) {
                finish(Status.CANCELLED, "cast_interrupted", false);
                return false;
            }
            if (differentChunks(destinationRegion, region(arrival().position()))
                    || hasUnloadedEntities(destination, region(arrival().position()))) {
                finish(Status.CANCELLED, "cast_interrupted", false);
                return false;
            }
            if (blockPlan != null && request.followCasterDestination()
                    && (!BlockPos.containing(arrival().position()).equals(
                    BlockPos.containing(Objects.requireNonNull(preview).destination().position()))
                    || !blockPlan.destinations().equals(preview.destinationBlocks()))) {
                var refreshed = BlockSpatialTransfers.relocate(caster, blockPlan.id(), BlockPos.containing(arrival().position()), authority.blocks());
                if (refreshed.status() != BlockSpatialTransfers.Status.READY) {
                    finish(Status.FAILED, refreshed.detail(), refreshed.status() == BlockSpatialTransfers.Status.UNAVAILABLE);
                    return false;
                }
                blockPlan = refreshed.preview();
            }
            var plan = request.kind() == Kind.BLOCKS ? blockPlan : null;
            if (request.kind() == Kind.BLOCKS && plan == null) {
                finish(Status.FAILED, "missing_block_plan", false);
                return false;
            }
            var current = Objects.requireNonNull(preview);
            preview = new Preview(current.source(), arrival(), current.target(), current.candidates(),
                    plan == null ? List.of() : plan.sources(), plan == null ? List.of() : plan.destinations(), current.quote());
            var payment = authority.charge().debit(preview.quote().cp() - 20, preview.quote().iterationPoints());
            if (payment == null) {
                finish(Status.CANCELLED, "insufficient_cp", false);
                return false;
            }
            committing = true;
            try {
                boolean success;
                boolean refund;
                String resultDetail;
                boolean recovery;
                if (plan == null) {
                    var sourceAddress = new EntitySpatialTransfers.Address(source.dimension(), Objects.requireNonNull(entity).position());
                    var result = SingleEntityTransfer.transfer(caster, new EntitySpatialTransfers.Target(entity.getUUID(), sourceAddress), arrival(),
                            new EntitySpatialTransfers.Admission(authority.targets(), true, true, true, true, cooperativeTarget), residentOnly);
                    success = result.transferred();
                    refund = result.status() == EntitySpatialTransfers.Status.REJECTED || result.status() == EntitySpatialTransfers.Status.RECOVERY_REQUIRED;
                    recovery = result.status() == EntitySpatialTransfers.Status.RECOVERY_REQUIRED;
                    resultDetail = success ? "transferred" : result.status().name().toLowerCase(Locale.ROOT);
                } else {
                    var result = BlockSpatialTransfers.commit(caster, plan.id(), authority.blocks());
                    success = result.transferred();
                    refund = result.status() == BlockSpatialTransfers.Status.UNAVAILABLE || result.status() == BlockSpatialTransfers.Status.RECOVERY_REQUIRED;
                    recovery = result.status() == BlockSpatialTransfers.Status.RECOVERY_REQUIRED;
                    resultDetail = result.detail();
                }
                if (success) payment.commit();
                else payment.rollback();
                finish(success ? Status.TRANSFERRED : recovery ? Status.RECOVERY_REQUIRED : Status.FAILED, resultDetail, !success && refund);
                return success;
            } catch (RuntimeException failure) {
                payment.rollback();
                finish(Status.FAILED, "server_error", true);
                AcademyCraft.LOGGER.error("Spatial commit {} failed", id, failure);
                return false;
            } finally {
                committing = false;
            }
        }

        @Override
        public void cancel() {
            requireThread();
            if (!committing) finish(Status.CANCELLED, "cancelled", false);
        }

        void finish(Status result, String reason, boolean refund) {
            if (terminal) return;
            terminal = true;
            status = result;
            detail = reason;
            ACTIVE.remove(caster, this);
            if (blockPlan != null) BlockSpatialTransfers.cancel(caster, blockPlan.id());
            ChunkTicketLeaseManager.release(owner("source"));
            ChunkTicketLeaseManager.release(owner("destination"));
            if (refund || residentOnly && result != Status.TRANSFERRED) fee.rollback();
            else fee.commit();
            notifyChange();
        }

        void notifyChange() {
            try {
                authority.changed().accept(this);
            } catch (RuntimeException failure) {
                AcademyCraft.LOGGER.warn("Spatial status listener failed for {}", id, failure);
            }
        }

        private void requireThread() {
            if (!server.isSameThread())
                throw new IllegalStateException("Spatial operation handle requires server thread");
        }
    }
}
