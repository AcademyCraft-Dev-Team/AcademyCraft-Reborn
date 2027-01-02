package org.academy.internal.common.structure.upgrade.damage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.structure.*;
import org.academy.api.common.structure.upgrade.StructureCutDamage;
import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.api.common.structure.upgrade.StructurePathDamage;
import org.academy.api.common.util.ScopedBinding;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.structure.NativeStructureCollisionBoxes;
import org.academy.internal.common.structure.PreparedStructureImpactSweep;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.structure.space.NativeStructureBreakDrops;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.academy.internal.common.structure.transaction.StructureCellPayload;
import org.academy.internal.common.structure.upgrade.lifecycle.LiveStructureProvenance;
import org.academy.internal.common.sublevel.SubLevelFractures;
import org.academy.internal.common.sublevel.SubLevelMiningRecovery;
import org.academy.internal.common.util.LevelUtil;
import org.joml.Quaterniond;
import org.jspecify.annotations.Nullable;
import java.util.*;

@EventBusSubscriber
public final class LiveStructureDamage implements StructureDamage {
    public static final LiveStructureDamage INSTANCE = new LiveStructureDamage();
    private static final Map<MinecraftServer, LinkedHashMap<UUID, Operation>> SERVERS = new IdentityHashMap<>();
    private static final Map<DamageAuthorization.BudgetOwner, PathBudget> PATH_BUDGETS = new HashMap<>();
    private static final Map<MinecraftServer, ErosionBudget> EROSION_BUDGETS = new WeakHashMap<>();
    private static final boolean SMALL_CPU = Runtime.getRuntime().availableProcessors() <= 4;
    private static final long EROSION_SLICE_NS = SMALL_CPU ? 1_500_000 : 3_000_000;
    private static final StructurePose HOST_POSE = new StructurePose(Vec3.ZERO, new Quaterniond());

    private static final double PATH_SHAPE_MARGIN = 1;
    private static boolean mutating;

    private LiveStructureDamage() {
    }

    public static void fragmentCreated(ServerLevel host, StructureRef parent, StructureRef child) {
        requireThread(host);
        if (parent.id().equals(child.id()) || !parent.backend().equals(child.backend())
                || !parent.dimension().equals(child.dimension()) || !host.dimension().location().equals(parent.dimension()))
            return;
        var operations = SERVERS.get(host.getServer());
        if (operations == null) return;
        for (var operation : operations.values()) {
            if (!operation.active() || operation.context.host() != host || !operation.request.targets().descendants()
                    || !operation.targetFamily.contains(Operation.stable(parent))) continue;
            if (operation.targetFamily.size() >= 512) {
                operation.limitReached = true;
                continue;
            }
            operation.targetFamily.add(Operation.stable(child));
            operation.familyQuietUntil = Math.max(operation.familyQuietUntil, host.getGameTime() + 3);
        }
    }

    public static int sourceDescendantWitnesses(ServerLevel host, StructureRef source) {
        requireThread(host);
        var operations = SERVERS.get(host.getServer());
        if (operations == null) return 0;
        int maximum = 0;
        for (var operation : operations.values()) {
            if (operation.context.host() == host && operation.request.targets().descendants()
                    && operation.request.targets().only().map(value -> Operation.stable(value).equals(Operation.stable(source))).orElse(false))
                maximum = Math.max(maximum, operation.targetFamily.size() - 1);
        }
        return maximum;
    }

    public static Set<StructureRef> sourceFamilyWitnesses(ServerLevel host, StructureRef source) {
        requireThread(host);
        var operations = SERVERS.get(host.getServer());
        if (operations == null) return Set.of();
        var result = new HashSet<StructureRef>();
        for (var operation : operations.values()) {
            if (operation.context.host() == host && operation.request.targets().descendants()
                    && operation.request.targets().only().map(value -> Operation.stable(value).equals(Operation.stable(source))).orElse(false))
                result.addAll(operation.targetFamily);
        }
        return Set.copyOf(result);
    }

    public static void projectedCut(StructureDamage service, ActiveActor actor, StructureCutDamage.Request request,
                                    ProgramProjection projection) {
        if (actor.context().host() != projection.level() || !projection.origin().equals(request.start()))
            throw new IllegalArgumentException("Projection must match the cut origin");
        ScopedBinding.where(DamageAuthorization.PROJECTION, new DamageAuthorization.Projected(actor, projection))
                .run(() -> service.cut(actor, request));
    }

    private static void addPathCursor(PriorityQueue<PathCursor> cursors, @Nullable DamageDomain domain,
                                      Vec3 start, Vec3 end, double radius, AABB bounds, @Nullable DamageCutRegion cut) {
        var cursor = new DamagePathRegion.Cursor(start, end, radius + PATH_SHAPE_MARGIN, bounds,
                box -> cut == null || cut.intersects(box, HOST_POSE));
        if (cursor.hasNext()) cursors.add(new PathCursor(domain, cursor));
    }

    private static StructurePathDamage.Result pathFailure(StructureOperation.Status status, String detail) {
        return new StructurePathDamage.Result(status, detail, 0, new Receipt(0, 0, 0));
    }

    public static StructureOperation.Result<Batch> projectedQuery(StructureDamage service, ActiveActor actor,
                                                                  Request request, ProgramProjection projection) {
        if (!projection.origin().equals(request.center()) || actor.context().host() != projection.level())
            throw new IllegalArgumentException("Projection must match the impact origin");
        return ScopedBinding.where(DamageAuthorization.PROJECTION, new DamageAuthorization.Projected(actor, projection))
                .call(() -> service.query(actor, request));
    }

    private static @Nullable Observation freshUnmutatedSource(Operation operation, Observation original,
                                                              Map<DamageDomain, Long> revisions) {
        if (original.current(operation, revisions)) return original;
        if (!operation.request.targets().descendants() || original.domain == null || !original.domain.current()
                || operation.seen.contains(new Key(original.domain.handle().reference(), original.local))) return null;
        var fresh = Observation.read(operation, original.domain, original.local);
        return fresh != null && fresh.payload.equals(original.payload) && fresh.current(operation, revisions) ? fresh : null;
    }

    private static void prepare(Operation operation) {
        var host = operation.context.host();
        long now = host.getGameTime();
        if (operation.lastSlice == now) return;
        operation.lastSlice = now;
        operation.refreshBudget();
        try {

            for (var domain : StructureBackendRouter.damageDomains(host,
                    DamageRegion.bounds(operation.request.center(), operation.request.radius()), 256)) {
                if (operation.excludes(domain)) continue;
                var key = new Activation(domain.handle().reference(), domain.handle().runtimeId());
                if (operation.activations.contains(key)) continue;
                if (operation.activations.size() >= 512) throw new IllegalStateException("damage_activation_budget");
                operation.activations.add(key);
                operation.cursors.add(operation.cursor, operation.cursor(domain));
            }
        } catch (RuntimeException incomplete) {
            operation.phase = Phase.CANCELLED;
            operation.limitReached = true;
            return;
        }
        var result = new ArrayList<Observation>();
        while (operation.scansLeft > 0 && result.size() < operation.request.maxChanges() && !operation.finishedScan()) {
            operation.scansLeft--;
            Candidate candidate;
            if (!operation.retry.isEmpty()) candidate = operation.retry.removeFirst();
            else {
                var cursor = operation.cursors.get(operation.cursor);
                if (!cursor.cells.hasNext()) {
                    operation.cursor++;
                    continue;
                }
                candidate = new Candidate(cursor.domain, cursor.cells.next().immutable());
            }
            var local = candidate.local;
            var domain = candidate.domain;
            if (operation.seen.contains(new Key(domain == null ? null : domain.handle().reference(), local))) continue;
            try {
                var target = Observation.read(operation, domain, local);
                if (target != null) result.add(target);
            } catch (RuntimeException unavailable) {
                operation.deferred++;
            }
        }
        operation.prepared = List.copyOf(result);
        if (result.isEmpty() && operation.finishedScan() && operation.request.targets().descendants()) {
            if (operation.targetFamily.stream().anyMatch(reference -> SubLevelFractures
                    .topologyPending(host, reference))) {
                operation.familyQuietUntil = now + 3;
                return;
            }
            if (now >= operation.familyQuietUntil) operation.phase = Phase.COMPLETED;
            return;
        }
        operation.batch = new Batch(UUID.randomUUID(), operation.request, result.stream().map(Observation::cell).toList());
        operation.phase = Phase.READY;
    }

    private static void mutate(Operation op, Observation target, Map<DamageDomain, Long> revisions) {
        mutate(op, target, revisions, false);
    }

    private static boolean applyPathCell(Operation op, Observation target, Map<DamageDomain, Long> revisions,
                                         double limit, ErodedBlocks.@Nullable Reheated reheated) {
        var path = Objects.requireNonNull(op.path);
        var level = target.level(op);
        var pos = target.position();
        var state = target.payload.state();
        if (!path.perforate() || !BeamErosion.supports(level, pos, state)) {
            mutate(op, target, revisions);
            return true;
        }
        var start = path.start();
        var end = start.lerp(path.end(), limit);
        if (target.domain != null) {
            var origin = Vec3.atLowerCornerOf(target.domain.origin());
            start = target.pose.worldToLocalPoint(start).add(origin);
            end = target.pose.worldToLocalPoint(end).add(origin);
        }
        var edit = BeamErosion.plan(level, pos, state, start, end, path.radius());
        if (edit == null) return false;
        if (edit.collapses()) {
            mutate(op, target, revisions, true);
            return true;
        }
        if (!admit(op, target, pos, state) || !target.current(op, revisions)
                || !allowed(op.context) || ErodedBlocks.at(level, pos) != edit.previous()) {
            op.rejected++;
            return false;
        }
        if (reheated != null && reheated.collect(level, pos, edit)) return false;
        BeamErosion.apply(level, pos, edit);
        boolean changed = edit.previous() == null || !edit.previous().solid().sameOccupancy(edit.next().solid());
        if (changed && target.domain != null && target.domain.current()) {
            target.domain.changed();
            revisions.put(target.domain, target.domain.contentRevision());
        }
        return changed;
    }

    private static void mutate(Operation op, Observation target, Map<DamageDomain, Long> revisions, boolean erosionLoot) {
        var level = target.level(op);
        var position = target.position();
        var actor = op.context.actor();
        var host = op.context.host();
        NativeStructureBreakDrops.Scope drops = null;
        if (target.domain != null) {
            var handle = target.domain.handle();
            var localPoint = Vec3.atCenterOf(target.local);
            var hit = new StructureHit(new SpaceBlockRef(handle.reference(), target.local), handle.runtimeId(),
                    handle.geometryRevision(), target.pose, Direction.UP, localPoint,
                    target.pose.localToWorldPoint(localPoint), false);
            drops = NativeStructureBreakDrops.openProjected(host, level, hit, target.payload, target.entity,
                    target.domain.origin(), target.domain.localBounds().move(Vec3.atLowerCornerOf(target.domain.origin())).inflate(2));
        }
        try {
            boolean changed;
            if (target.payload.state().getDestroySpeed(level, position) < 0 || target.payload.state().isAir()
                    || op.path != null && op.path.includeFluids() && target.payload.state().getBlock() instanceof LiquidBlock) {
                changed = admit(op, target, position, target.payload.state()) && target.current(op, revisions) && allowed(op.context)
                        && clearFluid(level, actor instanceof ServerPlayer player ? player : null, position, target.payload.state());
                if (changed) op.broken++;
            } else {
                changed = LevelUtil.destroyBlockForAuthorizedAbility(level, position,
                        erosionLoot || op.request.drops() == DropPolicy.EXISTING_SKILL_RULES, actor,
                        new LevelUtil.BreakGuard(() -> target.current(op, revisions) && allowed(op.context), (pos, state) -> admit(op, target, pos, state),
                                pos -> scanNeighbor(op, target, pos),
                                () -> allowed(op.context) && sourceCurrent(op) && (target.domain == null
                                        || target.domain.current() && target.pose.equals(target.domain.handle().pose())),
                                pos -> {
                                    op.broken++;
                                    if (target.domain != null && target.domain.current()) target.domain.changed();
                                }), op.path == null || op.path.loot() == null ? null : op.path.loot()::drop,
                        op.path == null || op.path.silentNeighbors(), erosionLoot);
            }
            if (!changed) op.rejected++;
            if (drops != null) drops.publish();
            if (changed && op.path != null && op.path.spawnParticles()
                    && (op.cut == null && !op.path.perforate() || op.broken <= 8)) {
                var world = target.domain == null ? position : BlockPos.containing(target.pose.localToWorldPoint(Vec3.atCenterOf(target.local)));
                if (op.path.reportRemovedCells() && target.domain == null) {
                    var state = target.payload.state();
                    var sound = state.getSoundType();
                    host.playSound(null, world, sound.getBreakSound(), SoundSource.BLOCKS,
                            (sound.getVolume() + 1) / 2, sound.getPitch() * .8f);
                    host.sendParticles(new BlockParticleOption(
                                    ParticleTypes.BLOCK, state),
                            world.getX() + .5, world.getY() + .5, world.getZ() + .5, 5, .24, .24, .24, .035);
                } else {
                    host.levelEvent(2001, world, Block.getId(target.payload.state()));
                }
            }
        } catch (RuntimeException failure) {
            if (drops != null) SubLevelMiningRecovery.retain(host.getServer(), drops, failure);
            throw failure;
        } finally {
            if (drops != null) drops.close();
        }
    }

    private static boolean scanNeighbor(Operation op, Observation target, BlockPos position) {
        if (op.scansLeft <= 0) return false;
        op.scansLeft--;
        return target.domain == null ? loaded(target.level(op), position) : target.domain.chunk(position) != null;
    }

    private static boolean admit(Operation op, Observation target, BlockPos position, BlockState state) {
        if (!allowed(op.context) || !sourceCurrent(op) || op.changesLeft <= 0) return false;
        if (PayloadIsolation.locked(target.level(op), position)) return false;
        var local = target.domain == null ? position : position.subtract(target.domain.origin());
        if (target.domain != null && (!target.domain.current() || !target.pose.equals(target.domain.handle().pose())
                || !target.domain.localBounds().contains(Vec3.atCenterOf(local)))) return false;
        var key = new Key(target.domain == null ? null : target.domain.handle().reference(), local.immutable());
        if (op.seen.size() >= 65_536) {
            op.limitReached = true;
            return false;
        }
        if (!op.seen.add(key)) return false;
        op.changesLeft--;
        var world = target.domain == null ? position : BlockPos.containing(target.pose.localToWorldPoint(Vec3.atCenterOf(local)));
        var host = op.context.host();
        return loaded(host, world) && host.getWorldBorder().isWithinBounds(world)
                && op.context.mayBreak(world, state, target.domain == null ? Optional.empty()
                : Optional.of(new SpaceBlockRef(target.domain.handle().reference(), local)));
    }

    private static boolean clearFluid(ServerLevel level, @Nullable ServerPlayer actor, BlockPos pos, BlockState state) {
        if (state.getFluidState().isEmpty()) return false;
        if (state.getBlock() instanceof BucketPickup pickup && !pickup.pickupBlock(actor, level, pos, state).isEmpty())
            return true;
        if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
            return level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), Block.UPDATE_ALL);
        }
        return state.getBlock() instanceof LiquidBlock && level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    private static @Nullable DamageAuthorization context(Authority authority) {
        return DamageAuthorization.resolve(authority);
    }

    private static boolean allowed(DamageAuthorization context) {
        return context.allowed();
    }

    private static boolean available(DamageAuthorization context) {
        return context.available();
    }

    private static boolean sourceCurrent(Operation operation) {
        return operation.path == null || operation.path.sweep().flatMap(StructurePathDamage.Sweep::source)
                .map(value -> value.current(operation.context.host())).orElse(true);
    }

    private static @Nullable Operation lookup(Authority authority, UUID id) {
        var context = context(authority);
        if (context == null) return null;
        var host = context.host();
        requireThread(host);
        var registry = SERVERS.get(host.getServer());
        var op = registry == null ? null : registry.get(id);
        return op != null && op.context.same(context) ? op : null;
    }

    private static StructureOperation.Result<Progress> progress(Operation op) {
        return new StructureOperation.Result<>(op.phase == Phase.READY ? StructureOperation.Status.READY
                : op.active() ? StructureOperation.Status.RUNNING
                : op.phase == Phase.RECOVERY_REQUIRED || op.limitReached ? StructureOperation.Status.BLOCKED : StructureOperation.Status.COMPLETED,
                op.limitReached ? "damage_effect_cell_budget" : "damage_" + op.phase.name().toLowerCase(Locale.ROOT), Optional.of(op.id),
                Optional.of(new Progress(op.id, op.request.effectId(), op.phase, op.receipt(), Optional.ofNullable(op.batch))));
    }

    private static <T> StructureOperation.Result<T> failure(StructureOperation.Status status, String detail) {
        return new StructureOperation.Result<>(status, detail, Optional.empty(), Optional.empty());
    }

    private static void requireThread(ServerLevel host) {
        if (!host.getServer().isSameThread()) throw new IllegalStateException("Damage requires the server thread");
    }

    static boolean loaded(ServerLevel level, BlockPos position) {
        return !level.isOutsideBuildHeight(position) && level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4) != null;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        PATH_BUDGETS.entrySet().removeIf(entry -> entry.getKey().server() == event.getServer()
                && event.getServer().getTickCount() - entry.getValue().tick > 200);
        var registry = SERVERS.get(event.getServer());
        if (registry == null || mutating) return;
        registry.values().removeIf(op -> op.context.host().getGameTime() - (op.active() ? op.started : op.lastSlice) > (op.active() ? 1200 : 200));
        for (var op : registry.values())
            if (op.active() && !allowed(op.context)) {
                op.phase = Phase.CANCELLED;
                op.batch = null;
                op.prepared = List.of();
            }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
        EROSION_BUDGETS.remove(event.getServer());
        PATH_BUDGETS.keySet().removeIf(owner -> owner.server() == event.getServer());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beginTick(ServerTickEvent.Pre event) {
        var server = event.getServer();
        var budget = EROSION_BUDGETS.computeIfAbsent(server, ignored -> new ErosionBudget());
        budget.begin(server.getTickCount(), System.nanoTime());
    }

    public static boolean hasPathBudget(MinecraftServer server, UUID actor, boolean perforate) {
        var paths = PATH_BUDGETS.get(new DamageAuthorization.BudgetOwner(server, actor));
        if (paths != null) {
            paths.refresh(server.getTickCount());
            if (paths.scans < 2048 || paths.changes < 16) return false;
        }
        var erosion = EROSION_BUDGETS.get(server);
        return !perforate || erosion == null || erosion.slice(server.getTickCount()) > 0;
    }

    @Override
    public StructurePathDamage.Result path(Authority authority, StructurePathDamage.Request path) {
        return path(authority, path, null, null);
    }

    @Override
    public StructurePathDamage.Result path(Authority authority, StructurePathDamage.Request path,
                                           StructurePathDamage.Transmission transmission) {
        return path(authority, path, null, Objects.requireNonNull(transmission));
    }

    @Override
    public StructureCutDamage.Result cut(Authority authority, StructureCutDamage.Request cut) {

        double exactRadius = Math.hypot(cut.halfWidth(), cut.halfThickness());
        float radius = (float) exactRadius;
        if (radius < exactRadius) radius = Math.nextUp(radius);
        var result = path(authority, new StructurePathDamage.Request(cut.start(), cut.end(), radius,
                Integer.MAX_VALUE, cut.drops(), true, false, cut.simulate(), false, false, cut.loot()), cut, null);
        return new StructureCutDamage.Result(result.status(), result.detail(), result.receipt());
    }

    private StructurePathDamage.Result path(Authority authority, StructurePathDamage.Request path,
                                            StructureCutDamage.@Nullable Request cut,
                                            StructurePathDamage.@Nullable Transmission transmission) {
        var context = context(authority);
        if (context == null) return pathFailure(StructureOperation.Status.DENIED, "damage_authority_unavailable");
        requireThread(context.host());
        if (!available(context) || !path.simulate() && !allowed(context)) {
            return pathFailure(StructureOperation.Status.DENIED, "damage_actor_unavailable");
        }
        if (mutating) return pathFailure(StructureOperation.Status.CONFLICT, "damage_callback_reentry");
        var host = context.host();
        for (var point : List.of(path.start(), path.end())) {
            if (Math.abs(point.x) > 30_000_000 || Math.abs(point.z) > 30_000_000
                    || StructureBackendRouter.privateBlockPosition(host, BlockPos.containing(point))) {
                return pathFailure(StructureOperation.Status.DENIED, "damage_requires_host_coordinates");
            }
        }
        var budget = PATH_BUDGETS.computeIfAbsent(context.budgetOwner(), ignored -> new PathBudget());
        budget.refresh(host.getServer().getTickCount());
        var op = new Operation(context, new Request(UUID.randomUUID(), path.start(), 0, 0,
                32768, 1024, path.drops()), List.of());
        op.path = path;
        op.sweep = path.sweep().map(value -> new PreparedStructureImpactSweep(
                value.localBoxes(), value.previous(), value.current())).orElse(null);
        op.cut = cut;
        op.cutRegion = cut == null ? null : new DamageCutRegion(cut);
        if (!sourceCurrent(op)) return pathFailure(StructureOperation.Status.STALE, "damage_sweep_source_changed");
        if (!path.simulate() && !context.claim(op.id))
            return pathFailure(StructureOperation.Status.DENIED, "damage_launch_already_claimed_or_unavailable");

        var extensive = path.perforate() && !path.simulate() && (path.radius() >= .5 || path.start().distanceToSqr(path.end()) >= 64);
        var erosionBudget = extensive ? EROSION_BUDGETS.computeIfAbsent(host.getServer(), ignored -> new ErosionBudget()) : null;
        long started = extensive ? System.nanoTime() : 0;
        long deadline = Long.MAX_VALUE;
        if (erosionBudget != null) {
            long slice = erosionBudget.slice(host.getServer().getTickCount());
            if (slice <= 0) return pathFailure(StructureOperation.Status.BLOCKED, "erosion_tick_budget");
            deadline = started + slice;
        }
        int scans = op.scansLeft = Math.min(32768, budget.scans);
        int changes = op.changesLeft = Math.min(1024, budget.changes);
        var touched = new LinkedHashSet<DamageDomain>();
        var reheated = extensive ? new ErodedBlocks.Reheated() : null;
        List<BlockPos> removedWorldCells = path.reportRemovedCells() && !path.simulate() ? new ArrayList<>() : List.of();
        double limit = 1;
        Cell obstruction = null;
        String detail = "damage_path_complete";
        var status = StructureOperation.Status.COMPLETED;
        mutating = true;
        try {
            var cursors = new PriorityQueue<PathCursor>(Comparator.comparingDouble(value -> value.cells.frontier()));
            var domains = StructureBackendRouter.damageDomains(host,
                    DamagePathRegion.bounds(path.start(), path.end(), path.radius() + PATH_SHAPE_MARGIN), 256);
            for (var domain : domains) {
                if (!path.targets().includes(domain.handle().reference())) continue;
                var pose = domain.handle().pose();
                addPathCursor(cursors, domain, pose.worldToLocalPoint(path.start()), pose.worldToLocalPoint(path.end()),
                        path.radius(), domain.localBounds(), null);
            }
            if (path.targets().host()) addPathCursor(cursors, null, path.start(), path.end(), path.radius(),
                    new AABB(-30_000_000, host.getMinBuildHeight(), -30_000_000, 30_000_000, (host.getMaxBuildHeight() - 1), 30_000_000), op.cutRegion);
            var selected = new ArrayList<PathTarget>();
            int pendingGeometry = 0;
            while (!cursors.isEmpty() && cursors.peek().cells.frontier() < limit) {
                if (!sourceCurrent(op)) {
                    limit = Math.min(limit, cursors.peek().cells.frontier());
                    detail = "damage_sweep_source_changed";
                    status = StructureOperation.Status.STALE;
                    break;
                }
                if (op.scansLeft <= 0 || extensive && pendingGeometry >= 16 && (op.scansLeft & 63) == 0 && System.nanoTime() >= deadline) {
                    limit = Math.min(limit, cursors.peek().cells.frontier());
                    detail = "damage_path_scan_budget";
                    status = StructureOperation.Status.BLOCKED;
                    break;
                }
                op.scansLeft--;
                var cursor = cursors.remove();
                var cell = cursor.cells.step();
                if (cursor.cells.hasNext()) cursors.add(cursor);
                if (cell == null) continue;
                var domain = cursor.domain;
                var level = domain == null ? host : domain.storage();
                var position = domain == null ? cell.position() : domain.position(cell.position());
                try {
                    if (domain == null && StructureBackendRouter.privateBlockPosition(host, position)) continue;
                    if (PayloadIsolation.locked(level, position)
                            || (domain == null ? !loaded(level, position) : !domain.current() || domain.chunk(position) == null)) {
                        throw new IllegalStateException("damage_path_unavailable_cell");
                    }
                    boolean repeat = false;
                    Observation target = null;
                    double entry = Double.POSITIVE_INFINITY;
                    if (extensive && domain == null && transmission == null && op.sweep == null && op.cut == null) {
                        var state = host.getBlockState(position);
                        if (state.isAir() && state.getFluidState().isEmpty()) continue;
                        if (BeamErosion.supports(host, position, state)
                                && LevelUtil.canBreakBlock(state, new DamageShapeView(host, null), position, path.miningLevel())) {
                            var origin = Vec3.atLowerCornerOf(position);
                            var start = path.start().subtract(origin);
                            var end = path.end().subtract(origin);
                            var original = BeamErosion.original(state);
                            entry = DamagePathRegion.entry(start, end, MaterialGrid.UNIT.inflate(path.radius()));
                            if (!Double.isFinite(entry)
                                    || !original.touchesBeam(start, end, path.radius(), MaterialGrid.UNIT)) continue;
                            var old = ErodedBlocks.at(host, position);
                            repeat = old != null && (old.solid().repeatsBore(start, end, path.radius(), MaterialGrid.UNIT, original)
                                    || !old.solid().touchesBeam(start, end, path.radius(), MaterialGrid.UNIT));
                            if (original == MaterialGrid.FULL && host.getBlockEntity(position) == null)
                                target = new Observation(null, position, HOST_POSE, 0, new StructureBlockData(state, null), null);
                        }
                    }
                    if (target == null) {
                        int deferred = op.deferred;
                        target = Observation.read(op, domain, cell.position());
                        if (op.deferred != deferred) throw new IllegalStateException("damage_path_observation_changed");
                        if (target == null) continue;
                        entry = target.pathEntry(op);
                    }
                    boolean fluid = path.includeFluids() && target.payload.state().getBlock() instanceof LiquidBlock;
                    if (!fluid && !LevelUtil.canBreakBlock(target.payload.state(), new DamageShapeView(level, domain), position, path.miningLevel())) {
                        if (path.canBlock() && entry < limit) {
                            limit = entry;
                            obstruction = target.cell();
                        }
                    } else {
                        selected.add(new PathTarget(target, entry));
                        if (!repeat) pendingGeometry++;
                    }
                } catch (RuntimeException unavailable) {
                    op.deferred++;
                    limit = Math.min(limit, cell.entry());
                    detail = "damage_path_coverage_unavailable";
                    status = StructureOperation.Status.BLOCKED;
                }
            }
            if (!path.simulate() || transmission != null) {
                selected.sort(Comparator.comparingDouble(PathTarget::entry));
            }
            if (transmission != null) {
                var length = path.start().distanceTo(path.end());
                for (var hit : selected) {
                    if (hit.entry() >= limit) break;
                    var target = hit.target();
                    var view = new DamageShapeView(target.level(op), target.domain);
                    if (!transmission.passes(target.payload.state(), view, target.position(), hit.entry() * length)) {
                        limit = hit.entry();
                        obstruction = target.cell();
                        break;
                    }
                }
            }
            if (!path.simulate()) {
                var revisions = new IdentityHashMap<DamageDomain, Long>();
                for (var selection : selected) {
                    var target = selection.target;
                    if (target.domain != null) revisions.putIfAbsent(target.domain, target.revision);
                }
                int geometryChanges = 0;
                for (var selection : selected) {
                    if (selection.entry >= limit) break;
                    if (op.changesLeft <= 0 || extensive && geometryChanges >= (SMALL_CPU ? 2 : 4) && System.nanoTime() >= deadline) {
                        limit = selection.entry;
                        detail = "damage_path_change_budget";
                        status = StructureOperation.Status.BLOCKED;
                        break;
                    }
                    var target = selection.target;

                    if (target.alreadyGone(op)) continue;
                    if (!allowed(context)) {
                        op.rejected++;
                        limit = selection.entry;
                        detail = "damage_path_stale";
                        status = StructureOperation.Status.STALE;
                        break;
                    }
                    if (!target.current(op, revisions)) {
                        if (op.cut != null && target.domain == null) {
                            var refreshed = Observation.read(op, null, target.local);
                            if (refreshed == null || refreshed.alreadyGone(op)) continue;
                            if (refreshed.current(op, revisions)) {
                                target = refreshed;
                            } else {
                                op.rejected++;
                                limit = selection.entry;
                                detail = "damage_path_stale";
                                status = StructureOperation.Status.STALE;
                                break;
                            }
                        } else {
                            op.rejected++;
                            limit = selection.entry;
                            detail = "damage_path_stale";
                            status = StructureOperation.Status.STALE;
                            break;
                        }
                    }
                    int rejectionsBefore = op.rejected;
                    int brokenBefore = op.broken;
                    try {
                        if (target.domain == null) {
                            if (applyPathCell(op, target, revisions, limit, reheated)) geometryChanges++;
                        } else {
                            touched.add(target.domain);
                            var domainTarget = target;
                            double end = limit;
                            if (StructureContexts.call(target.domain.handle(),
                                    ignored -> applyPathCell(op, domainTarget, revisions, end, null)))
                                geometryChanges++;
                        }
                    } finally {
                        if (target.domain != null && target.domain.current()
                                && !StructureCellPayload.readBlock(target.level(op), target.position()).equals(target.payload)) {
                            target.domain.changed();
                            revisions.put(target.domain, target.domain.contentRevision());
                        }
                    }
                    if (path.reportRemovedCells() && target.domain == null && op.broken > brokenBefore
                            && removedWorldCells.size() < 48 && host.getBlockState(target.position()).isAir()) {
                        removedWorldCells.add(target.position().immutable());
                    }
                    if (op.rejected > rejectionsBefore) {
                        limit = selection.entry;
                        detail = "damage_path_break_rejected";
                        status = StructureOperation.Status.DENIED;
                        break;
                    }
                }
            }
        } catch (RuntimeException failure) {

            limit = 0;
            detail = "damage_path_recovery_required";
            status = StructureOperation.Status.BLOCKED;
            AcademyCraft.LOGGER.error("Structure path damage {} stopped; never replay this call", op.id, failure);
        } finally {
            try {
                if (reheated != null) reheated.flush(host);
                for (var domain : touched) domain.flush();
            } catch (RuntimeException failure) {
                limit = 0;
                detail = "damage_path_geometry_recovery";
                status = StructureOperation.Status.BLOCKED;
                AcademyCraft.LOGGER.error("Structure path geometry refresh requires recovery", failure);
            } finally {
                budget.scans -= scans - op.scansLeft;
                budget.changes -= changes - op.changesLeft;
                if (erosionBudget != null) erosionBudget.spent += System.nanoTime() - started;
                mutating = false;
            }
        }
        return new StructurePathDamage.Result(status, detail, limit * path.start().distanceTo(path.end()), op.receipt(),
                Optional.ofNullable(obstruction), removedWorldCells);
    }

    @Override
    public StructureOperation.Result<Batch> query(Authority authority, Request request) {
        var context = context(authority);
        if (context == null) return failure(StructureOperation.Status.DENIED, "damage_authority_unavailable");
        var host = context.host();
        requireThread(host);
        if (!allowed(context)) return failure(StructureOperation.Status.DENIED, "damage_actor_unavailable");
        if (Math.abs(request.center().x) > 30_000_000 || Math.abs(request.center().z) > 30_000_000
                || !host.isInWorldBounds(BlockPos.containing(request.center()))
                || StructureBackendRouter.privateBlockPosition(host, BlockPos.containing(request.center()))) {
            return failure(StructureOperation.Status.DENIED, "damage_requires_host_coordinates");
        }
        if (mutating) return failure(StructureOperation.Status.CONFLICT, "damage_callback_reentry");
        var registry = SERVERS.computeIfAbsent(host.getServer(), ignored -> new LinkedHashMap<>());
        if (registry.containsKey(request.effectId()))
            return failure(StructureOperation.Status.CONFLICT, "damage_effect_already_submitted");
        if (registry.size() >= 256 || registry.values().stream().filter(Operation::active).count() >= 16) {
            return failure(StructureOperation.Status.CONFLICT, "damage_capacity");
        }
        Operation operation;
        try {
            operation = new Operation(context, request,
                    StructureBackendRouter.damageDomains(host, DamageRegion.bounds(request.center(), request.radius()), 256));
        } catch (RuntimeException unavailable) {
            return failure(StructureOperation.Status.BLOCKED, "damage_coverage_unavailable");
        }
        if (!context.claim(request.effectId()))
            return failure(StructureOperation.Status.DENIED, "damage_launch_already_claimed_or_unavailable");
        registry.put(request.effectId(), operation);
        prepare(operation);
        return new StructureOperation.Result<>(!operation.active() ? StructureOperation.Status.BLOCKED
                : operation.batch == null ? StructureOperation.Status.RUNNING : StructureOperation.Status.READY,
                "damage_query", Optional.of(operation.id), Optional.<Batch>ofNullable(operation.batch));
    }

    @Override
    public StructureOperation.Result<Receipt> apply(Authority authority, Batch batch) {
        var operation = lookup(authority, batch.request().effectId());
        if (operation == null) return failure(StructureOperation.Status.DENIED, "damage_plan_owner");
        if (mutating || operation.batch != batch || operation.phase != Phase.READY) {
            return failure(StructureOperation.Status.STALE, "damage_plan_not_current");
        }
        if (!allowed(operation.context)) return failure(StructureOperation.Status.DENIED, "damage_actor_unavailable");
        long now = operation.context.host().getGameTime();
        if (operation.lastApplied == now) return new StructureOperation.Result<>(StructureOperation.Status.RUNNING,
                "damage_wait_next_tick", Optional.of(operation.id), Optional.of(operation.receipt()));
        operation.refreshBudget();
        operation.lastApplied = now;
        operation.batch = null;
        operation.phase = Phase.APPLYING;
        mutating = true;
        var touched = new LinkedHashSet<DamageDomain>();
        try {
            var revisions = new IdentityHashMap<DamageDomain, Long>();
            for (var target : operation.prepared) {
                if (target.domain != null) revisions.putIfAbsent(target.domain, target.revision);
            }
            for (var original : operation.prepared) {
                if (!allowed(operation.context)) {
                    operation.rejected++;
                    continue;
                }
                var target = freshUnmutatedSource(operation, original, revisions);
                if (target == null) {
                    operation.rejected++;
                    continue;
                }
                if (operation.changesLeft <= 0) {
                    operation.retry.addLast(new Candidate(target.domain, target.local));
                    continue;
                }
                try {
                    if (target.domain == null) mutate(operation, target, revisions);
                    else {
                        touched.add(target.domain);
                        StructureContexts.run(target.domain.handle(), ignored -> mutate(operation, target, revisions));
                    }
                } finally {
                    if (target.domain != null && target.domain.current()
                            && !StructureCellPayload.readBlock(target.level(operation), target.position()).equals(target.payload)) {
                        target.domain.changed();
                        revisions.put(target.domain, target.domain.contentRevision());
                    }
                }
            }
            if (operation.request.targets().descendants()) operation.familyQuietUntil = now + 3;
            operation.phase = operation.limitReached ? Phase.CANCELLED : operation.finishedScan()
                    && !operation.request.targets().descendants() ? Phase.COMPLETED : Phase.QUERYING;
        } catch (RuntimeException failure) {
            operation.phase = Phase.RECOVERY_REQUIRED;
            AcademyCraft.LOGGER.error("Structure damage {} stopped after callback failure; never replay this effect", operation.id, failure);
        } finally {
            operation.prepared = List.of();
            try {
                for (var domain : touched) domain.flush();
            } catch (RuntimeException failure) {
                operation.phase = Phase.RECOVERY_REQUIRED;
                AcademyCraft.LOGGER.error("Structure damage {} geometry refresh requires recovery", operation.id, failure);
            } finally {
                mutating = false;
            }
        }
        return new StructureOperation.Result<>(operation.active() ? StructureOperation.Status.RUNNING
                : operation.phase == Phase.COMPLETED ? StructureOperation.Status.COMPLETED : StructureOperation.Status.BLOCKED,
                "damage_" + operation.phase.name().toLowerCase(Locale.ROOT), Optional.of(operation.id), Optional.of(operation.receipt()));
    }

    @Override
    public StructureOperation.Result<Progress> status(Authority authority, UUID operationId) {
        var operation = lookup(authority, operationId);
        if (operation == null) return failure(StructureOperation.Status.DENIED, "damage_operation_owner");
        if (!allowed(operation.context)) return failure(StructureOperation.Status.DENIED, "damage_actor_unavailable");
        if (!mutating && operation.phase == Phase.QUERYING && allowed(operation.context)) prepare(operation);
        return progress(operation);
    }

    @Override
    public StructureOperation.Result<Progress> cancel(Authority authority, UUID operationId) {
        var operation = lookup(authority, operationId);
        if (operation == null) return failure(StructureOperation.Status.DENIED, "damage_operation_owner");
        if (mutating) return failure(StructureOperation.Status.CONFLICT, "damage_callback_reentry");
        if (operation.active()) {
            operation.phase = Phase.CANCELLED;
            operation.batch = null;
            operation.prepared = List.of();
        }
        return progress(operation);
    }

    private record PathCursor(@Nullable DamageDomain domain, DamagePathRegion.Cursor cells) {
    }

    private record PathTarget(Observation target, double entry) {
    }

    private static final class ErosionBudget {
        int tick = Integer.MIN_VALUE;
        long spent, tickStart;

        void begin(int now, long nanos) {
            tick = now;
            spent = 0;
            tickStart = nanos;
        }

        long slice(int now) {
            long nanos = System.nanoTime();
            if (tick != now) begin(now, nanos);

            return Math.min(32_000_000 - (nanos - tickStart),
                    Math.min(EROSION_SLICE_NS, 3 * EROSION_SLICE_NS - spent));
        }
    }

    private static final class PathBudget {
        long tick = Long.MIN_VALUE;
        int scans, changes;

        void refresh(long now) {
            if (tick != now) {
                tick = now;
                scans = 65536;
                changes = 2048;
            }
        }
    }

    private record Key(@Nullable StructureRef structure, BlockPos position) {
    }

    private record Activation(StructureRef structure, UUID runtime) {
    }

    private record Candidate(@Nullable DamageDomain domain, BlockPos local) {
    }

    private record Cursor(@Nullable DamageDomain domain, Iterator<BlockPos> cells) {
    }

    private static final class Operation {
        final UUID id;
        final DamageAuthorization context;
        final Request request;
        final List<Cursor> cursors = new ArrayList<>();
        final Set<Activation> activations = new HashSet<>();
        final Set<StructureRef> targetFamily = new HashSet<>();
        final Set<StructureRef> initialSources = new HashSet<>();
        final Set<Key> seen = new HashSet<>();
        final ArrayDeque<Candidate> retry = new ArrayDeque<>();
        final long started;
        final Map<AABB, Boolean> sweepIntersections = new HashMap<>();
        StructurePathDamage.@Nullable Request path;
        StructureCutDamage.@Nullable Request cut;
        @Nullable DamageCutRegion cutRegion;
        long lastSlice = Long.MIN_VALUE, lastApplied = Long.MIN_VALUE, budgetTick = Long.MIN_VALUE;
        long familyQuietUntil;
        int cursor, scansLeft, changesLeft, broken, rejected, deferred;
        int sweepTestsLeft = 2_000_000;
        @Nullable PreparedStructureImpactSweep sweep;
        boolean limitReached;
        Phase phase = Phase.QUERYING;
        @Nullable Batch batch;
        List<Observation> prepared = List.of();

        Operation(DamageAuthorization context, Request request, List<DamageDomain> domains) {
            this.context = context;
            this.request = request;
            this.id = request.effectId();
            var host = context.host();
            started = host.getGameTime();
            request.targets().only().ifPresent(value -> targetFamily.add(stable(value)));
            for (var domain : domains) initialSources.add(stable(domain.handle().reference()));

            for (var domain : domains) {
                if (excludes(domain)) continue;
                activations.add(new Activation(domain.handle().reference(), domain.handle().runtimeId()));
                cursors.add(cursor(domain));
            }
            if (request.targets().host())
                cursors.add(new Cursor(null, DamageRegion.cells(request.center(), request.radius(),
                        new AABB(-30_000_000, host.getMinBuildHeight(), -30_000_000, 30_000_000, (host.getMaxBuildHeight() - 1), 30_000_000))));
        }

        private static StructureRef stable(StructureRef value) {
            return new StructureRef(value.id(), value.dimension(), value.backend(), 0);
        }

        boolean excludes(DamageDomain domain) {
            var reference = domain.handle().reference();
            if (request.targets().includes(reference) || targetFamily.contains(stable(reference))) return false;

            if (!request.targets().descendants() || initialSources.contains(stable(reference))) return true;
            var metadata = LiveStructureProvenance
                    .metadata(context.host().getServer(), reference).orElse(null);
            if (metadata != null && metadata.createdGameTime() >= started
                    && metadata.parent().map(value -> targetFamily.contains(stable(value))).orElse(false)) {
                targetFamily.add(stable(reference));
                return false;
            }
            return true;
        }

        boolean active() {
            return phase == Phase.QUERYING || phase == Phase.READY || phase == Phase.APPLYING;
        }

        Cursor cursor(DamageDomain domain) {
            return new Cursor(domain, DamageRegion.cells(domain.handle().pose().worldToLocalPoint(request.center()), request.radius(), domain.localBounds()));
        }

        void refreshBudget() {
            long tick = context.host().getGameTime();
            if (tick != budgetTick) {
                budgetTick = tick;
                scansLeft = request.maxScans();
                changesLeft = request.maxChanges();
            }
        }

        boolean finishedScan() {
            return cursor >= cursors.size() && retry.isEmpty();
        }

        Receipt receipt() {
            return new Receipt(broken, rejected, deferred);
        }

        boolean sweepIntersects(AABB box) {
            var cached = sweepIntersections.get(box);
            if (cached != null) return cached;
            var result = Objects.requireNonNull(sweep).test(box, sweepTestsLeft);
            sweepTestsLeft -= result.tests();
            if (!result.complete()) throw new IllegalStateException("damage_sweep_shape_budget");

            if (sweepIntersections.size() < 65_536) sweepIntersections.put(box, result.intersects());
            return result.intersects();
        }
    }

    private record Observation(@Nullable DamageDomain domain, BlockPos local, StructurePose pose,
                               long revision, StructureBlockData payload,
                               @Nullable BlockEntity entity) {
        static @Nullable Observation read(Operation op, @Nullable DamageDomain domain, BlockPos local) {
            if (domain == null && StructureBackendRouter.privateBlockPosition(op.context.host(), local)) return null;
            if (domain != null && !domain.current()) {
                op.deferred++;
                return null;
            }
            if (domain != null && !domain.localBounds().contains(Vec3.atCenterOf(local))) return null;
            var level = domain == null ? op.context.host() : domain.storage();
            var position = domain == null ? local : domain.position(local);
            if (PayloadIsolation.locked(level, position)) {
                op.deferred++;
                return null;
            }
            if (level.isOutsideBuildHeight(position) || (domain == null ? !loaded(level, position) : domain.chunk(position) == null)) {
                op.deferred++;
                return null;
            }
            var state = level.getBlockState(position);
            if (state.isAir() && state.getFluidState().isEmpty()) return null;
            var pose = domain == null ? new StructurePose(Vec3.ZERO, new Quaterniond()) : domain.handle().pose();
            long revision = domain == null ? 0 : domain.contentRevision();
            var payload = StructureCellPayload.readBlock(level, position);
            var entity = level.getBlockEntity(position);
            var observed = new Observation(domain, local, pose, revision, payload, entity);
            if (op.path != null) {
                if (!Double.isFinite(observed.pathEntry(op))) return null;
            } else if (domain == null) {
                if (!DamageRegion.hostCell(op.request.center(), op.request.radius(), local)) return null;
            } else {
                var shape = state.getShape(new DamageShapeView(domain), position);
                var center = pose.worldToLocalPoint(op.request.center()).subtract(Vec3.atLowerCornerOf(local));
                if (shape.toAabbs().stream().noneMatch(box -> DamageRegion.intersects(center, op.request.radius(), box)))
                    return null;
            }
            if (!observed.current(op, Map.of())) {
                op.deferred++;
                return null;
            }
            return observed;
        }

        ServerLevel level(Operation op) {
            return domain == null ? op.context.host() : domain.storage();
        }

        BlockPos position() {
            return domain == null ? local : domain.position(local);
        }

        Cell cell() {
            return new Cell(domain == null ? Optional.of(local) : Optional.empty(), domain == null ? Optional.empty()
                    : Optional.of(new SpaceBlockRef(domain.handle().reference(), local)), revision,
                    Integer.toHexString(payload.state().hashCode()) + ":" + StructureCellPayload.digest(payload));
        }

        boolean current(Operation op, Map<DamageDomain, Long> revisions) {
            if (!sourceCurrent(op)) return false;
            if (domain != null && (!domain.current() || domain.contentRevision() != revisions.getOrDefault(domain, revision)
                    || !pose.equals(domain.handle().pose()))) return false;
            var level = level(op);
            var position = position();
            if (PayloadIsolation.locked(level, position)) return false;
            if (domain == null && pose == HOST_POSE) {

                return loaded(level, position) && level.getBlockState(position) == payload.state()
                        && level.getBlockEntity(position) == null;
            }
            if (!(domain == null ? loaded(level, position) : domain.chunk(position) != null)
                    || level.getBlockEntity(position) != entity || !StructureCellPayload.readBlock(level, position).equals(payload))
                return false;
            if (op.path != null) {
                if (!Double.isFinite(pathEntry(op))) return false;
                if (domain != null && (!domain.current() || domain.contentRevision() != revisions.getOrDefault(domain, revision)
                        || !pose.equals(domain.handle().pose()))) return false;
            } else if (domain != null) {
                var center = pose.worldToLocalPoint(op.request.center()).subtract(Vec3.atLowerCornerOf(local));
                if (payload.state().getShape(new DamageShapeView(domain), position).toAabbs().stream()
                        .noneMatch(box -> DamageRegion.intersects(center, op.request.radius(), box))) return false;
                if (!domain.current() || domain.contentRevision() != revisions.getOrDefault(domain, revision)
                        || !pose.equals(domain.handle().pose())) return false;
            }
            return level.getBlockEntity(position) == entity && StructureCellPayload.readBlock(level, position).equals(payload);
        }

        double pathEntry(Operation op) {
            var path = Objects.requireNonNull(op.path);
            var start = (domain == null ? path.start() : pose.worldToLocalPoint(path.start())).subtract(Vec3.atLowerCornerOf(local));
            var end = (domain == null ? path.end() : pose.worldToLocalPoint(path.end())).subtract(Vec3.atLowerCornerOf(local));
            var view = new DamageShapeView(level(op), domain);
            if (op.cut != null && !op.cut.materials().accepts(payload.state(), view, position())) {
                return Double.POSITIVE_INFINITY;
            }
            var shape = payload.state().getCollisionShape(view, position());
            if (shape.isEmpty()) shape = payload.state().getShape(view, position());
            if (op.cutRegion != null) {
                var boxes = shape.isEmpty() ? List.of(new AABB(0, 0, 0, 1, 1, 1)) : shape.toAabbs();
                double result = Double.POSITIVE_INFINITY;
                for (var box : boxes)
                    if (op.cutRegion.intersects(box.move(local), pose)) {
                        result = Math.min(result, DamagePathRegion.entry(start, end, box.inflate(path.radius())));
                    }
                return result;
            }
            if (shape.isEmpty() && path.includeFluids() && !payload.state().getFluidState().isEmpty()) {
                return DamagePathRegion.entry(start, end, new AABB(0, 0, 0, 1, 1, 1).inflate(path.radius()));
            }
            double result = Double.POSITIVE_INFINITY;
            for (var box : shape.toAabbs()) {
                if (path.sweep().isPresent()) {
                    var worldBox = NativeStructureCollisionBoxes.transformBox(box.move(local), pose);
                    if (!op.sweepIntersects(worldBox)) continue;
                }
                result = Math.min(result, DamagePathRegion.entry(start, end, box.inflate(path.radius())));
            }
            return result;
        }

        boolean alreadyGone(Operation op) {
            var level = level(op);
            var position = position();
            if (PayloadIsolation.locked(level, position)) return false;
            if (domain != null && !domain.current()) return domain.retiringEmptyCell(local, pose);
            if (domain != null && !pose.equals(domain.handle().pose())) return false;
            if (!(domain == null ? loaded(level, position) : domain.chunk(position) != null)) return false;
            var current = level.getBlockState(position);
            return current.isAir() && current.getFluidState().isEmpty() && level.getBlockEntity(position) == null;
        }
    }
}
