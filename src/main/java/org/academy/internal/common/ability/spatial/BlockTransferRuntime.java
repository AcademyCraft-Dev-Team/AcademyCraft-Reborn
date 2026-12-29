package org.academy.internal.common.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.spatial.BlockSpatialTransfers;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.academy.internal.common.structure.BlockStructureTransferState;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.academy.internal.common.structure.transaction.StructureCellPayload;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

import static org.academy.api.server.ability.spatial.BlockSpatialTransfers.Status;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class BlockTransferRuntime {
    private static final Map<UUID, Plan> PLANS = new HashMap<>();
    private static final Map<Identifier, BlockSpatialTransfers.Adapter> ADAPTERS = new LinkedHashMap<>();
    private static final Set<String> VANILLA_ENTITIES = Set.of("chest", "trapped_chest", "barrel", "furnace",
            "blast_furnace", "smoker", "hopper", "dispenser", "dropper", "shulker_box");

    private BlockTransferRuntime() {}

    private enum Preparation { SELECTION, TRANSLATION, DIRECT_PREVIEW, DIRECT }

    public static synchronized void register(Identifier id, BlockSpatialTransfers.Adapter adapter) {
        if (ADAPTERS.putIfAbsent(Objects.requireNonNull(id), Objects.requireNonNull(adapter)) != null) {
            throw new IllegalArgumentException("Duplicate spatial block adapter " + id);
        }
    }

    public static BlockSpatialTransfers.Result prepare(LivingEntity actor, BlockSpatialTransfers.Request request,
                                                       BiPredicate<ServerLevel, BlockPos> permission) {
        return prepare(actor, request, permission, Preparation.SELECTION);
    }

    static BlockSpatialTransfers.Preview requireSelectionPreview(BlockSpatialTransfers.Result prepared) {
        return Objects.requireNonNull(prepared.preview(), "Ready block selection requires a registered preview");
    }

    public static BlockSpatialTransfers.Result prepareTranslation(LivingEntity actor, BlockPos source, BlockPos offset,
                                                                  BiPredicate<ServerLevel, BlockPos> permission) {
        return prepare(actor, translation(actor, source, offset), permission, Preparation.TRANSLATION);
    }

    private static BlockSpatialTransfers.Request translation(LivingEntity actor, BlockPos source, BlockPos offset) {
        var level = actor.level().dimension();
        return new BlockSpatialTransfers.Request(level, List.of(source), level, source.offset(offset), Rotation.NONE);
    }

    /** A direct preview never registers a plan. Execution owns its fresh plan only for this call. */
    public static BlockSpatialTransfers.Result directTranslation(LivingEntity actor, BlockPos source, BlockPos offset,
            BiPredicate<ServerLevel, BlockPos> permission, boolean execute) {
        var mode = execute ? Preparation.DIRECT : Preparation.DIRECT_PREVIEW;
        var binding = PrecisionTarget.current(actor);
        var world = binding == null ? actor.level().dimension() : binding.level().dimension();
        var request = new BlockSpatialTransfers.Request(world, List.of(source), world, source.offset(offset), Rotation.NONE);
        var result = prepare(actor, request, permission, mode);
        if (!execute || result.preview() == null) return result;
        var id = result.preview().id();
        try {
            return commit(actor, id, permission);
        } finally {
            cancel(actor, id);
        }
    }

    static BlockSpatialTransfers.Request alignTranslation(BlockSpatialTransfers.Request request, BlockPos origin) {
        // A selected chest or door half need not be the minimum corner after its partner is added.
        var offset = request.anchor().subtract(request.positions().getFirst());
        return new BlockSpatialTransfers.Request(request.source(), request.positions(), request.destination(),
                origin.offset(offset), request.rotation());
    }

    private static BlockSpatialTransfers.Result prepare(LivingEntity actor, BlockSpatialTransfers.Request request,
                                                        BiPredicate<ServerLevel, BlockPos> permission, Preparation mode) {
        var server = requireServer(actor);
        var source = server.getLevel(request.source());
        var destination = server.getLevel(request.destination());
        if (source == null || destination == null) return failure(Status.UNAVAILABLE, "dimension_unavailable");
        if (!actor.isAlive() || actor.isRemoved() || actor.isSpectator()) return failure(Status.DENIED, "actor_unavailable");
        if (PLANS.values().stream().filter(plan -> plan.server == server).count() >= 128) return failure(Status.UNAVAILABLE, "plan_budget");
        try {
            boolean direct = mode == Preparation.DIRECT || mode == Preparation.DIRECT_PREVIEW;
            var positions = expand(source, request.positions());
            if (positions == null) return direct ? failure(Status.UNAVAILABLE, "source_unloaded")
                    : failure(Status.UNSUPPORTED, "payload_unavailable");
            var origin = minimum(positions);
            if (mode != Preparation.SELECTION) request = alignTranslation(request, origin);
            var maximum = maximum(positions);
            int width = maximum.getX() - origin.getX() + 1;
            int height = maximum.getY() - origin.getY() + 1;
            int depth = maximum.getZ() - origin.getZ() + 1;
            if (Math.max(width, Math.max(height, depth)) > BlockSpatialTransfers.MAX_SPAN) return failure(Status.UNSUPPORTED, "selection_span");
            var cells = new ArrayList<Cell>();
            var vacancies = new ArrayList<BlockPos>();
            for (var position : positions) {
                if (!source.isLoaded(position) || direct && hasUnloadedNeighbors(source, position))
                    return failure(Status.UNAVAILABLE, "source_unloaded");
                if (isTransferBlocked(actor, source, position, permission)) return failure(Status.DENIED, "source_permission");
                var image = StructureCellPayload.read(source, position);
                if (image.state().isAir()) { vacancies.add(position); continue; }
                var offset = rotate(position.subtract(origin), width, depth, request.rotation());
                var target = request.anchor().offset(offset);
                if (source == destination && positions.contains(target)) return failure(Status.BLOCKED, "selection_overlap");
                if (!destination.isLoaded(target) || direct && hasUnloadedNeighbors(destination, target))
                    return failure(Status.UNAVAILABLE, "destination_unloaded");
                if (isTransferBlocked(actor, destination, target, permission)) return failure(Status.DENIED, "destination_permission");
                if (PayloadIsolation.locked(source, position) || PayloadIsolation.locked(destination, target)) {
                    return failure(Status.BLOCKED, "payload_locked");
                }
                String rejected = rejection(source, position, image, direct);
                if (rejected != null) return failure(Status.UNSUPPORTED, rejected);
                var before = StructureCellPayload.read(destination, target);
                if (!replaceable(before) || direct && !before.state().isAir()) return failure(Status.BLOCKED, "destination_occupied");
                if (!destination.getEntities((Entity) null, new AABB(target), entity -> entity.isAlive() && entity.isPickable()).isEmpty()) {
                    return failure(Status.BLOCKED, "destination_entity");
                }
                var adapter = adapter(image);
                var moved = adapter == null ? new StructureBlockData(image.state().rotate(request.rotation()), image.blockEntityData())
                        : adapter.transform(source, position, destination, target, request.rotation(), image);
                moved = StructureCellPayload.normalize(Objects.requireNonNull(moved));
                BlockStructureTransferState.validateWrite(destination, target, moved.state(), moved.blockEntityData());
                // An upper half depends on the lower half being installed in this same transaction.
                if (direct && !(moved.state().hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                        && moved.state().getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER)
                        && !moved.state().canSurvive(destination, target)) return failure(Status.BLOCKED, "destination_support");
                cells.add(new Cell(position, target, image, before, moved, source.getBlockEntity(position)));
            }
            if (cells.isEmpty()) return failure(Status.STALE, "source_empty");
            if (mode == Preparation.DIRECT_PREVIEW) return new BlockSpatialTransfers.Result(Status.READY, null, "ready");
            var id = UUID.randomUUID();
            var preview = new BlockSpatialTransfers.Preview(id, cells.stream().map(Cell::from).toList(),
                    cells.stream().map(Cell::to).toList(), cells.size());
            PLANS.put(id, new Plan(server, actor, source, destination, List.copyOf(cells), preview,
                    request, List.copyOf(vacancies), server.overworld().getGameTime() + 100));
            return new BlockSpatialTransfers.Result(Status.READY, preview, "ready");
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return failure(Status.UNSUPPORTED, "payload_unavailable");
        }
    }

    public static BlockSpatialTransfers.Result commit(LivingEntity actor, UUID id, BiPredicate<ServerLevel, BlockPos> permission) {
        var server = requireServer(actor);
        var plan = PLANS.get(id);
        if (plan == null || plan.actor != actor || plan.server != server || server.overworld().getGameTime() >= plan.expires) {
            return failure(Status.STALE, "plan_expired");
        }
        PLANS.remove(id, plan);
        if (!actor.isAlive() || actor.isRemoved() || actor.isSpectator()) return failure(Status.DENIED, "actor_unavailable");
        for (var position : plan.vacancies) {
            if (!plan.source.isLoaded(position) || !plan.source.getBlockState(position).isAir()) return failure(Status.STALE, "source_changed");
        }
        var refreshed = new ArrayList<Cell>();
        for (var cell : plan.cells) {
            if (!plan.source.isLoaded(cell.from) || !plan.destination.isLoaded(cell.to)) return failure(Status.UNAVAILABLE, "chunk_unloaded");
            if (isTransferBlocked(actor, plan.source, cell.from, permission) || isTransferBlocked(actor, plan.destination, cell.to, permission)) {
                return failure(Status.DENIED, "permission_changed");
            }
            if (PayloadIsolation.locked(plan.source, cell.from) || PayloadIsolation.locked(plan.destination, cell.to)) {
                return failure(Status.BLOCKED, "payload_locked");
            }
            var current = StructureCellPayload.read(plan.source, cell.from);
            if (!current.state().equals(cell.source.state())
                    || cell.sourceEntity != null && plan.source.getBlockEntity(cell.from) != cell.sourceEntity
                    || cell.sourceEntity == null && !current.equals(cell.source)
                    || !StructureCellPayload.read(plan.destination, cell.to).equals(cell.before)) return failure(Status.STALE, "source_changed");
            // The exact source state has already passed its mode-specific allowlist.
            String rejected = rejection(plan.source, cell.from, current, cell.source.state().getBlock() instanceof BedBlock);
            if (rejected != null) return failure(Status.UNSUPPORTED, rejected);
            if (!plan.destination.getEntities((Entity) null, new AABB(cell.to), entity -> entity.isAlive() && entity.isPickable()).isEmpty()) {
                return failure(Status.BLOCKED, "destination_entity");
            }
            var adapter = adapter(current);
            var after = adapter == null ? new StructureBlockData(current.state().rotate(plan.request.rotation()), current.blockEntityData())
                    : adapter.transform(plan.source, cell.from, plan.destination, cell.to, plan.request.rotation(), current);
            after = StructureCellPayload.normalize(after);
            BlockStructureTransferState.validateWrite(plan.destination, cell.to, after.state(), after.blockEntityData());
            refreshed.add(new Cell(cell.from, cell.to, current, cell.before, after, cell.sourceEntity));
        }
        var result = BlockTransferTransactions.commit(new Plan(plan.server, actor, plan.source, plan.destination,
                List.copyOf(refreshed), plan.preview, plan.request, plan.vacancies, plan.expires));
        if (result.transferred() && plan.source == plan.destination) {
            for (var cell : refreshed) {
                try {
                    VectorSpaceRuntime.blockTransferred(actor, plan.source, cell.from, cell.to, cell.source.state().getBlock());
                } catch (RuntimeException failure) {
                    AcademyCraft.LOGGER.warn("Failed to observe completed block transfer at {}", cell.from, failure);
                }
            }
        }
        return result;
    }

    public static BlockSpatialTransfers.Result relocate(LivingEntity actor, UUID id, BlockPos anchor,
                                                        BiPredicate<ServerLevel, BlockPos> permission) {
        var server = requireServer(actor);
        var previous = PLANS.get(id);
        if (previous == null || previous.actor != actor || previous.server != server
                || server.overworld().getGameTime() >= previous.expires) return failure(Status.STALE, "plan_expired");
        var request = previous.request;
        var prepared = prepare(actor, new BlockSpatialTransfers.Request(request.source(), request.positions(),
                request.destination(), anchor, request.rotation()), permission);
        if (prepared.status() != Status.READY) return prepared;
        var replacement = PLANS.get(requireSelectionPreview(prepared).id());
        boolean sameSource = replacement.cells.size() == previous.cells.size() && replacement.vacancies.equals(previous.vacancies);
        if (sameSource) {
            for (int index = 0; index < previous.cells.size(); index++) {
                var before = previous.cells.get(index);
                var after = replacement.cells.get(index);
                if (!before.from.equals(after.from) || !before.source.state().equals(after.source.state())
                        || before.sourceEntity != after.sourceEntity || before.sourceEntity == null && !before.source.equals(after.source)) {
                    sameSource = false;
                    break;
                }
            }
        }
        if (!sameSource) {
            PLANS.remove(replacement.preview.id());
            return failure(Status.STALE, "source_changed");
        }
        PLANS.remove(id);
        return prepared;
    }

    public static void cancel(LivingEntity actor, UUID id) {
        requireServer(actor);
        var plan = PLANS.get(id);
        if (plan != null && plan.actor == actor) PLANS.remove(id);
    }

    // Support checks and neighbor notifications must not load a chunk across a cell boundary.
    private static boolean hasUnloadedNeighbors(ServerLevel level, BlockPos pos) {
        int x = pos.getX(), z = pos.getZ();
        var chunks = level.getChunkSource();
        return ((x & 15) == 0 && chunks.getChunkNow((x - 1) >> 4, z >> 4) == null)
                || ((x & 15) == 15 && chunks.getChunkNow((x + 1) >> 4, z >> 4) == null)
                || ((z & 15) == 0 && chunks.getChunkNow(x >> 4, (z - 1) >> 4) == null)
                || ((z & 15) == 15 && chunks.getChunkNow(x >> 4, (z + 1) >> 4) == null);
    }

    private static boolean isTransferBlocked(LivingEntity actor, ServerLevel level, BlockPos position,
                                     BiPredicate<ServerLevel, BlockPos> permission) {
        return position.getY() < level.getMinY() || position.getY() >= level.getMaxY()
                || StructureBackendRouter.privateBlockPosition(level, position)
                || !level.getWorldBorder().isWithinBounds(position)
                || (actor instanceof ServerPlayer player && !player.getAbilities().mayBuild)
                || !actor.mayInteract(level, position) || !level.mayInteract(actor, position) || !permission.test(level, position);
    }

    private static boolean replaceable(StructureBlockData data) {
        return data.blockEntityData() == null && data.state().getFluidState().isEmpty()
                && (data.state().isAir() || data.state().canBeReplaced());
    }

    private static String rejection(ServerLevel source, BlockPos position, StructureBlockData image, boolean allowBeds) {
        if (image.state().getDestroySpeed(source, position) < 0) return "unbreakable";
        if (!image.state().getFluidState().isEmpty() && !image.state().hasProperty(BlockStateProperties.WATERLOGGED)) return "fluid_unsupported";
        if (source.getBlockTicks().hasScheduledTick(position, image.state().getBlock()) && !StructureCellPayload.inventoryContainer(image.state())) {
            return "scheduled_tick_pending";
        }
        var entity = source.getBlockEntity(position);
        if (entity instanceof Container container) {
            for (var player : source.getServer().getPlayerList().getPlayers()) {
                for (var slot : player.containerMenu.slots) {
                    if (slot.container == container || slot.container instanceof CompoundContainer combined && combined.contains(container)) {
                        return "container_in_use";
                    }
                }
            }
        }
        if (image.state().hasBlockEntity()) {
            if (entity == null || image.blockEntityData() == null) return "block_entity_missing";
            var type = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType());
            boolean bed = allowBeds && image.state().getBlock() instanceof BedBlock && type != null && type.getPath().equals("bed");
            if (bed && image.state().getValue(BedBlock.OCCUPIED)) return "bed_occupied";
            if (type == null || !type.getNamespace().equals("minecraft") || !bed && !VANILLA_ENTITIES.contains(type.getPath())) {
                var adapter = adapter(image);
                if (adapter == null) return "block_entity_unsupported";
            }
        }
        var adapter = adapter(image);
        return adapter == null ? null : adapter.rejection(source, position, image);
    }

    private static synchronized BlockSpatialTransfers.Adapter adapter(StructureBlockData image) {
        for (var adapter : ADAPTERS.values()) if (adapter.supports(image)) return adapter;
        return null;
    }

    /** Associated vanilla parts are selected together before charging or removing any block. */
    private static @Nullable List<BlockPos> expand(ServerLevel source, List<BlockPos> selected) {
        var positions = new LinkedHashSet<>(selected);
        var queue = new ArrayList<>(selected);
        for (int index = 0; index < queue.size(); index++) {
            var position = queue.get(index);
            if (!source.isLoaded(position)) return null;
            var state = source.getBlockState(position);
            BlockPos partner = null;
            if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                partner = position.relative(state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? Direction.UP : Direction.DOWN);
            } else if (state.getBlock() instanceof BedBlock) {
                partner = position.relative(state.getValue(BedBlock.PART) == BedPart.FOOT
                        ? state.getValue(BedBlock.FACING) : state.getValue(BedBlock.FACING).getOpposite());
            } else if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                partner = position.relative(ChestBlock.getConnectedDirection(state));
            }
            if (partner != null) {
                if (!source.isLoaded(partner)) return null;
                if (!source.getBlockState(partner).is(state.getBlock())) throw new IllegalArgumentException("Incomplete associated blocks");
                if (positions.add(partner)) queue.add(partner);
            }
            if (positions.size() > BlockSpatialTransfers.MAX_CELLS) throw new IllegalArgumentException("Associated block budget");
        }
        if (!StructureCellPayload.completePairs(source, positions)) throw new IllegalArgumentException("Incomplete container");
        return List.copyOf(positions);
    }

    static BlockPos minimum(List<BlockPos> positions) {
        return new BlockPos(positions.stream().mapToInt(BlockPos::getX).min().orElseThrow(),
                positions.stream().mapToInt(BlockPos::getY).min().orElseThrow(), positions.stream().mapToInt(BlockPos::getZ).min().orElseThrow());
    }

    private static BlockPos maximum(List<BlockPos> positions) {
        return new BlockPos(positions.stream().mapToInt(BlockPos::getX).max().orElseThrow(),
                positions.stream().mapToInt(BlockPos::getY).max().orElseThrow(), positions.stream().mapToInt(BlockPos::getZ).max().orElseThrow());
    }

    public static BlockPos rotate(BlockPos offset, int width, int depth, Rotation rotation) {
        return switch (rotation) {
            case NONE -> offset;
            case CLOCKWISE_90 -> new BlockPos(depth - 1 - offset.getZ(), offset.getY(), offset.getX());
            case CLOCKWISE_180 -> new BlockPos(width - 1 - offset.getX(), offset.getY(), depth - 1 - offset.getZ());
            case COUNTERCLOCKWISE_90 -> new BlockPos(offset.getZ(), offset.getY(), width - 1 - offset.getX());
        };
    }

    static MinecraftServer requireServer(LivingEntity actor) {
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) throw new IllegalStateException("Block transfer requires server thread");
        return level.getServer();
    }

    static BlockSpatialTransfers.Result failure(Status status, String detail) { return new BlockSpatialTransfers.Result(status, null, detail); }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        PLANS.values().removeIf(plan -> plan.server == event.getServer() && plan.expires <= event.getServer().overworld().getGameTime());
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { PLANS.values().removeIf(plan -> plan.server == event.getServer()); }

    record Cell(BlockPos from, BlockPos to, StructureBlockData source, StructureBlockData before,
                StructureBlockData after, BlockEntity sourceEntity) {
        Cell(BlockPos from, BlockPos to, StructureBlockData source, StructureBlockData before, StructureBlockData after) {
            this(from, to, source, before, after, null);
        }
    }
    record Plan(MinecraftServer server, LivingEntity actor, ServerLevel source, ServerLevel destination,
                List<Cell> cells, BlockSpatialTransfers.Preview preview, BlockSpatialTransfers.Request request,
                List<BlockPos> vacancies, long expires) {}
}
