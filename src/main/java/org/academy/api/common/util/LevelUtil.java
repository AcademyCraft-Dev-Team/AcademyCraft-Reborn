package org.academy.api.common.util;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.ability.AbilityBlockDrops;
import org.academy.api.server.ability.AbilityEffectPolicy;
import org.academy.internal.common.ability.meltdowner.skills.lv2.MiningBeam;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.server.storage.SpatialStorageService;
import org.apache.commons.lang3.tuple.Pair;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public class LevelUtil {
    static final int SILENT_BLOCK_UPDATE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    public static double getValidViewDistance(Entity entity, double targetDistance) {
        var startPos = entity.getEyePosition();
        var direction = Vec3.directionFromRotation(entity.getXRot(), entity.getYRot()).scale(targetDistance);
        var targetPos = startPos.add(direction);
        if (entity.level() instanceof ServerLevel) {
            return WorldBlockTargets.clip(entity, startPos, targetPos, ClipContext.Block.COLLIDER)
                    .position().distanceTo(startPos);
        }
        var hitResult = entity.level().clip(new ClipContext(startPos, targetPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
        return (hitResult.getType() != HitResult.Type.MISS) ? hitResult.getLocation().distanceTo(startPos) : targetDistance;
    }

    public static boolean canBreakBlock(BlockState blockState, int miningLevel) {
        return canBreakBlock(blockState, null, null, miningLevel);
    }

    /** Uses the actual world and position for blocks with context-dependent hardness. */
    public static boolean canBreakBlock(
            BlockState blockState, @Nullable BlockGetter level, @Nullable BlockPos pos, int miningLevel
    ) {
        if (miningLevel < 0 || blockState.getDestroySpeed(level, pos) < 0.0f) {
            return false;
        }
        if (isUnrestrictedMiningLevel(miningLevel)) return true;
        return switch (miningLevel) {
            case 2 -> !blockState.is(BlockTags.NEEDS_DIAMOND_TOOL);
            case 1 -> !blockState.is(BlockTags.NEEDS_IRON_TOOL) && !blockState.is(BlockTags.NEEDS_DIAMOND_TOOL);
            case 0 ->
                    !blockState.is(BlockTags.NEEDS_DIAMOND_TOOL) && !blockState.is(BlockTags.NEEDS_IRON_TOOL) && !blockState.is(BlockTags.NEEDS_STONE_TOOL);
            default -> false;
        };
    }

    static boolean isUnrestrictedMiningLevel(int miningLevel) {
        return miningLevel >= 3;
    }

    public static Pair<Boolean, Double> destroyBlocksAlongPath(Level level, Vec3 start, Vec3 end, float radius, int miningLevel, boolean dropBlock, boolean spawnParticles, boolean canBlock, boolean simulate) {
        return destroyBlocksAlongPath(
                level,
                start,
                end,
                radius,
                miningLevel,
                dropBlock,
                spawnParticles,
                canBlock,
                simulate,
                null
        );
    }

    public static Pair<Boolean, Double> destroyBlocksAlongPath(
            Level level,
            Vec3 start,
            Vec3 end,
            float radius,
            int miningLevel,
            boolean dropBlock,
            boolean spawnParticles,
            boolean canBlock,
            boolean simulate,
            @Nullable ServerPlayer breaker
    ) {
        return destroyBlocksAlongPath(
                level,
                start,
                end,
                radius,
                miningLevel,
                dropBlock,
                spawnParticles,
                canBlock,
                simulate,
                breaker,
                null
        );
    }

    public static Pair<Boolean, Double> destroyBlocksAlongPath(
            Level level,
            Vec3 start,
            Vec3 end,
            float radius,
            int miningLevel,
            boolean dropBlock,
            boolean spawnParticles,
            boolean canBlock,
            boolean simulate,
            @Nullable ServerPlayer breaker,
            @Nullable BlockDropHandler dropHandler
    ) {
        return destroyBlocksAlongPathInternal(
                level,
                start,
                end,
                radius,
                miningLevel,
                dropBlock,
                spawnParticles,
                canBlock,
                simulate,
                breaker,
                dropHandler,
                false,
                false
        );
    }

    public static Pair<Boolean, Double> destroyBlocksAlongPathSilently(
            ServerLevel level,
            Vec3 start,
            Vec3 end,
            float radius,
            int miningLevel,
            boolean canBlock,
            boolean simulate,
            @Nullable ServerPlayer breaker
    ) {
        return destroyBlocksAlongPathInternal(
                level,
                start,
                end,
                radius,
                miningLevel,
                false,
                false,
                canBlock,
                simulate,
                breaker,
                null,
                true,
                true
        );
    }

    /**
     * Breaks a single block with ability attribution and drops, without the vanilla 2001
     * destroy effect (block particles and break sound).
     */
    public static boolean destroyBlockSilently(
            Level level,
            BlockPos pos,
            boolean dropBlock,
            @Nullable ServerPlayer breaker
    ) {
        var before = level.getBlockState(pos);
        var entity = level.getBlockEntity(pos);
        return destroyBlockSilently(level, pos, dropBlock, breaker,
                () -> level.getBlockState(pos) == before && level.getBlockEntity(pos) == entity);
    }

    /** Ability removal with caller-owned activation/payload/pose validation across mod callbacks. */
    public static boolean destroyBlockSilently(Level level, BlockPos pos, boolean dropBlock,
                                               @Nullable ServerPlayer breaker,
                                               java.util.function.BooleanSupplier stillCurrent) {
        return destroyBlockSilently(level, pos, dropBlock, breaker, stillCurrent,
                (position, state) -> canAbilityBreak(level, position, state, breaker));
    }

    /** The admission callback also budgets and protects unsupported neighbouring cells. */
    public static boolean destroyBlockSilently(Level level, BlockPos pos, boolean dropBlock,
                                               @Nullable ServerPlayer breaker,
                                               java.util.function.BooleanSupplier stillCurrent,
                                               java.util.function.BiPredicate<BlockPos, BlockState> admission) {
        return destroyBlockSilently(level, pos, dropBlock, breaker,
                new BreakGuard(stillCurrent, admission, ignored -> true, () -> true, ignored -> {}));
    }

    /** Bounded, protected callbacks used by world/structure ability destruction, never transfer. */
    public record BreakGuard(java.util.function.BooleanSupplier stillCurrent,
                             java.util.function.BiPredicate<BlockPos, BlockState> admission,
                             java.util.function.Predicate<BlockPos> scanNeighbor,
                             java.util.function.BooleanSupplier spaceCurrent,
                             java.util.function.Consumer<BlockPos> removed) {}

    public static boolean destroyBlockSilently(Level level, BlockPos pos, boolean dropBlock,
                                               @Nullable ServerPlayer breaker, BreakGuard guard) {
        return destroyBlockForAbility(level, pos, dropBlock, breaker, guard, null, true);
    }

    /** Shared primary-cell mutation; caller projects outputs and effects for private structures. */
    public static boolean destroyBlockForAbility(Level level, BlockPos pos, boolean dropBlock,
            @Nullable ServerPlayer breaker, BreakGuard guard, @Nullable BlockDropHandler loot,
            boolean silentNeighbors) {
        return destroyBlockForAuthorizedAbility(level, pos, dropBlock, breaker, guard, loot, silentNeighbors);
    }

    /** Caller must authorize every cell; a missing entity never grants permission. Keeps real loot attribution. */
    public static boolean destroyBlockForAuthorizedAbility(Level level, BlockPos pos, boolean dropBlock,
            @Nullable Entity source, BreakGuard guard, @Nullable BlockDropHandler loot, boolean silentNeighbors) {
        return destroyBlockForAuthorizedAbility(level, pos, dropBlock, source, guard, loot, silentNeighbors, false);
    }

    public static boolean destroyBlockForAuthorizedAbility(Level level, BlockPos pos, boolean dropBlock,
            @Nullable Entity source, BreakGuard guard, @Nullable BlockDropHandler loot, boolean silentNeighbors,
            boolean retainFluid) {
        var breaker = source instanceof ServerPlayer player ? player : null;
        var state = level.getBlockState(pos);
        if (state.isAir() || !guard.stillCurrent.getAsBoolean()
                || !guard.admission.test(pos, state) || !guard.stillCurrent.getAsBoolean()) return false;
        try (var ignored = AbilityBlockDrops.capture(breaker)) {
            if (dropBlock || breaker != null && SpatialStorageService.hasEnabledUnit(breaker)) {
                var blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
                boolean handled = loot != null && breaker != null && level instanceof ServerLevel server
                        && loot.drop(server, pos, state, blockEntity, breaker);
                if (!handled) Block.dropResources(state, level, pos, blockEntity, source, ItemStack.EMPTY);
            }
            if (!guard.stillCurrent.getAsBoolean()) {
                // Loot callbacks may already have effects. Never overwrite the replacement or
                // pretend this is a rollback; projected callers retain the real output receipt.
                throw new IllegalStateException("Ability target changed during loot callbacks");
            }
            var replacement = retainFluid ? state.getFluidState().createLegacyBlock() : Blocks.AIR.defaultBlockState();
            if (silentNeighbors) {
                removeBlockAndUnsupportedNeighbors(level, pos, state, replacement, source, dropBlock,
                        guard.admission, guard.scanNeighbor, guard.spaceCurrent, guard.removed);
            } else if (level.setBlock(pos, replacement, Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS)) {
                guard.removed.accept(pos);
            }
        }
        return level.getBlockState(pos) != state;
    }

    private static Pair<Boolean, Double> destroyBlocksAlongPathInternal(
            Level level,
            Vec3 start,
            Vec3 end,
            float radius,
            int miningLevel,
            boolean dropBlock,
            boolean spawnParticles,
            boolean canBlock,
            boolean simulate,
            @Nullable ServerPlayer breaker,
            @Nullable BlockDropHandler dropHandler,
            boolean removeUnsupportedBlocksSilently,
            boolean includeFluids
    ) {
        var pathLength = start.distanceTo(end);
        if (level instanceof ServerLevel host && breaker != null) {
            try {
                var request = new org.academy.api.common.structure.upgrade.StructurePathDamage.Request(
                        start, end, radius, miningLevel, dropBlock
                        ? org.academy.api.common.structure.upgrade.StructureDamage.DropPolicy.EXISTING_SKILL_RULES
                        : org.academy.api.common.structure.upgrade.StructureDamage.DropPolicy.NO_DROPS,
                        spawnParticles, canBlock, simulate, removeUnsupportedBlocksSilently, includeFluids, dropHandler);
                var result = org.academy.api.common.structure.upgrade.StructureDamages.service().path(
                        new org.academy.api.common.structure.upgrade.StructureDamage.ActiveActor(
                                new org.academy.api.common.structure.upgrade.StructureOperation.ActorContext(host, breaker)), request);
                return Pair.of(result.distance() < pathLength, result.distance());
            } catch (IllegalArgumentException invalidPath) {
                return Pair.of(true, 0.0);
            }
        }
        var collectedBlocks = collectBlocksOptimized(
                level,
                start,
                end,
                radius,
                miningLevel,
                canBlock,
                includeFluids
        );

        var breakableBlocks = collectedBlocks.getLeft();
        var unbreakableBlocks = collectedBlocks.getRight();
        var minBlockedDist = calculateMinBlockedDistance(level, unbreakableBlocks, start, end, radius, pathLength, canBlock);

        if (!simulate) {
            destroyBreakableBlocks(
                    level,
                    breakableBlocks,
                    start,
                    end,
                    radius,
                    pathLength,
                    minBlockedDist,
                    dropBlock,
                    spawnParticles,
                    breaker,
                    dropHandler,
                    removeUnsupportedBlocksSilently
            );
        }
        return Pair.of(minBlockedDist < pathLength, minBlockedDist);
    }

    private static Pair<List<BlockPos>, List<BlockPos>> collectBlocksOptimized(
            Level level,
            Vec3 start,
            Vec3 end,
            float radius,
            int miningLevel,
            boolean canBlock,
            boolean includeFluids
    ) {
        var context = new BlockCollectionContext(
                level, start, end, radius, miningLevel, canBlock, includeFluids,
                new ArrayList<>(), new ArrayList<>(),
                new LongOpenHashSet(), new BlockPos.MutableBlockPos()
        );

        var dir = end.subtract(start).normalize();
        var length = start.distanceTo(end);
        // Step size heuristic: ensure we don't skip blocks meow
        var step = Math.max(0.5, radius * 0.8);

        ChunkAccess currentChunk = null;
        var currentChunkX = Integer.MAX_VALUE;
        var currentChunkZ = Integer.MAX_VALUE;

        for (double d = 0; d <= length; d += step) {
            var samplePoint = start.add(dir.scale(d));

            var minX = Mth.floor(samplePoint.x - radius);
            var maxX = Mth.floor(samplePoint.x + radius);
            var minZ = Mth.floor(samplePoint.z - radius);
            var maxZ = Mth.floor(samplePoint.z + radius);

            for (var x = minX; x <= maxX; x++) {
                for (var z = minZ; z <= maxZ; z++) {
                    var chunkX = SectionPos.blockToSectionCoord(x);
                    var chunkZ = SectionPos.blockToSectionCoord(z);

                    // Cache chunk lookup to avoid repeated map access meow
                    if (chunkX != currentChunkX || chunkZ != currentChunkZ) {
                        currentChunk = level.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                        currentChunkX = chunkX;
                        currentChunkZ = chunkZ;
                    }

                    if (currentChunk == null) continue;

                    var minY = Mth.floor(samplePoint.y - radius);
                    var maxY = Mth.floor(samplePoint.y + radius);

                    processChunkColumn(context, currentChunk, x, z, minY, maxY);
                }
            }
        }
        return Pair.of(context.breakable, context.unbreakable);
    }

    private static void processChunkColumn(BlockCollectionContext ctx, ChunkAccess chunk, int x, int z, int minY, int maxY) {
        for (var y = minY; y <= maxY; y++) {
            var posPacked = BlockPos.asLong(x, y, z);
            if (!ctx.visited.add(posPacked)) continue;

            var blockState = getBlockStateFast(chunk, ctx.level, x, y, z);
            if (blockState.isAir()) continue;

            checkAndCollectBlock(ctx, blockState, x, y, z);
        }
    }

    private static void checkAndCollectBlock(BlockCollectionContext ctx, BlockState state, int x, int y, int z) {
        ctx.mutablePos.set(x, y, z);
        var shape = getAbilityInteractionShape(state, ctx.level, ctx.mutablePos);
        var fluidVolume = shape.isEmpty() && !state.getFluidState().isEmpty();
        if (shape.isEmpty() && (!ctx.includeFluids || !fluidVolume)) return;

        var blockAABB = shape.isEmpty()
                ? new AABB(x, y, z, x + 1.0, y + 1.0, z + 1.0)
                : shape.bounds().move(x, y, z);
        // Sphere-AABB intersection check meow
        if (getIntersectionT(ctx.start, ctx.end, blockAABB.inflate(ctx.radius)) <= 1.0) {
            if (fluidVolume || canBreakBlock(state, ctx.level, ctx.mutablePos, ctx.miningLevel)) {
                ctx.breakable.add(ctx.mutablePos.immutable());
            } else if (ctx.canBlock) {
                ctx.unbreakable.add(ctx.mutablePos.immutable());
            }
        }
    }

    private static BlockState getBlockStateFast(ChunkAccess chunk, Level level, int x, int y, int z) {
        if (y < level.getMinY() || y >= level.getMaxY()) {
            return Blocks.AIR.defaultBlockState();
        }
        var sectionIndex = level.getSectionIndex(y);
        var section = chunk.getSection(sectionIndex);

        if (section.hasOnlyAir()) {
            return Blocks.AIR.defaultBlockState();
        }
        return section.getBlockState(x & 15, y & 15, z & 15);
    }

    private static double calculateMinBlockedDistance(Level level, List<BlockPos> unbreakableBlocks, Vec3 start, Vec3 end, float radius, double pathLength, boolean canBlock) {
        if (!canBlock || unbreakableBlocks.isEmpty()) {
            return pathLength;
        }
        var minT = 1.0;
        for (var pos : unbreakableBlocks) {
            var shape = getAbilityInteractionShape(level.getBlockState(pos), level, pos);
            if (shape.isEmpty()) continue;

            var t = getIntersectionT(start, end, shape.bounds().move(pos).inflate(radius));
            if (t < minT) {
                minT = t;
            }
        }
        return minT * pathLength;
    }

    private static void destroyBreakableBlocks(
            Level level,
            List<BlockPos> breakableBlocks,
            Vec3 start,
            Vec3 end,
            float radius,
            double pathLength,
            double minBlockedDist,
            boolean dropBlock,
            boolean spawnParticles,
            @Nullable ServerPlayer breaker,
            @Nullable BlockDropHandler dropHandler,
            boolean removeUnsupportedBlocksSilently
    ) {
        var air = Blocks.AIR.defaultBlockState();
        for (var pos : breakableBlocks) {
            var shape = getAbilityInteractionShape(level.getBlockState(pos), level, pos);
            if (shape.isEmpty()) continue;

            var t = getIntersectionT(start, end, shape.bounds().move(pos).inflate(radius));
            var dist = t * pathLength;

            if (dist < minBlockedDist) {
                var blockState = level.getBlockState(pos);
                if (!canAbilityBreak(level, pos, blockState, breaker)) continue;
                try (var dropScope = AbilityBlockDrops.capture(breaker)) {
                    // Capture BE before setting block to air meow
                    var blockEntity = blockState.hasBlockEntity() ? level.getBlockEntity(pos) : null;

                    if (dropBlock || breaker != null
                            && SpatialStorageService.hasEnabledUnit(breaker)) {
                        var handled = breaker != null && level instanceof ServerLevel serverLevel
                                && dropHandler != null
                                && dropHandler.drop(serverLevel, pos, blockState, blockEntity, breaker);
                        if (!handled) Block.dropResources(blockState, level, pos, blockEntity, breaker, ItemStack.EMPTY);
                    }
                    if (removeUnsupportedBlocksSilently) {
                        removeBlockAndUnsupportedNeighbors(level, pos, blockState, air, breaker, dropBlock);
                    } else {
                        level.setBlock(pos, air, Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
                        if (spawnParticles) {
                            level.levelEvent(2001, pos, Block.getId(blockState));
                        }
                    }
                }
            }
        }
    }

    private static void removeBlockAndUnsupportedNeighbors(
            Level level,
            BlockPos pos,
            BlockState state,
            BlockState air,
            @Nullable ServerPlayer breaker,
            boolean dropNeighbors
    ) {
        removeBlockAndUnsupportedNeighbors(level, pos, state, air, breaker, dropNeighbors,
                (position, candidate) -> canAbilityBreak(level, position, candidate, breaker), ignored -> true, () -> true, ignored -> {});
    }

    private static void removeBlockAndUnsupportedNeighbors(Level level, BlockPos pos, BlockState state,
            BlockState replacement, @Nullable Entity source, boolean dropNeighbors,
            java.util.function.BiPredicate<BlockPos, BlockState> admission,
            java.util.function.Predicate<BlockPos> scanNeighbor, java.util.function.BooleanSupplier spaceCurrent,
            java.util.function.Consumer<BlockPos> onRemoved) {
        var breaker = source instanceof ServerPlayer player ? player : null;
        var removedBlocks = new ArrayList<RemovedBlock>();
        var pending = new ArrayDeque<BlockPos>();
        var visited = new LongOpenHashSet();

        // Suppress automatic shape propagation here. Otherwise an unsupported plant is routed
        // through Block.updateOrDestroy -> Level.destroyBlock, which emits event 2001.
        if (level.setBlock(pos, replacement, SILENT_BLOCK_UPDATE_FLAGS)) {
            onRemoved.accept(pos);
            removedBlocks.add(new RemovedBlock(pos, state.getBlock()));
            enqueueNeighbors(pos, pending, visited);
        }

        while (!pending.isEmpty()) {
            var candidate = pending.removeFirst();
            if (!scanNeighbor.test(candidate)) continue;
            var candidateState = level.getBlockState(candidate);
            if (candidateState.isAir() || candidateState.canSurvive(level, candidate)) continue;
            var candidateEntity = level.getBlockEntity(candidate);
            if (!admission.test(candidate, candidateState)
                    || !spaceCurrent.getAsBoolean() || level.getBlockState(candidate) != candidateState || level.getBlockEntity(candidate) != candidateEntity) continue;
            if (dropNeighbors || breaker != null && SpatialStorageService.hasEnabledUnit(breaker)) {
                Block.dropResources(candidateState, level, candidate, level.getBlockEntity(candidate), source, ItemStack.EMPTY);
            }
            if (!spaceCurrent.getAsBoolean() || level.getBlockState(candidate) != candidateState || level.getBlockEntity(candidate) != candidateEntity) {
                throw new IllegalStateException("Ability neighbour changed during loot callbacks");
            }
            if (!level.setBlock(candidate, Blocks.AIR.defaultBlockState(), SILENT_BLOCK_UPDATE_FLAGS)) continue;
            onRemoved.accept(candidate);

            removedBlocks.add(new RemovedBlock(candidate, candidateState.getBlock()));
            enqueueNeighbors(candidate, pending, visited);
        }

        for (var removed : removedBlocks) {
            level.updateNeighborsAt(removed.pos, removed.block);
        }
    }

    private static void enqueueNeighbors(
            BlockPos pos,
            ArrayDeque<BlockPos> pending,
            LongOpenHashSet visited
    ) {
        for (var direction : Direction.values()) {
            var neighbor = pos.relative(direction);
            if (visited.add(neighbor.asLong())) pending.addLast(neighbor);
        }
    }

    /**
     * Ability beams interact with visible block geometry, not only entity collision geometry.
     * Snow layers and powder snow deliberately expose an empty collision shape in several
     * contexts, while their outline shape still describes the volume the beam must hit.
     */
    static VoxelShape getAbilityInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        var collision = state.getCollisionShape(level, pos);
        return selectAbilityInteractionShape(collision, state.getShape(level, pos));
    }

    static VoxelShape selectAbilityInteractionShape(VoxelShape collision, VoxelShape outline) {
        return collision.isEmpty() ? outline : collision;
    }

    public static boolean canAbilityBreak(
            Level level,
            BlockPos pos,
            BlockState state,
            @Nullable ServerPlayer breaker
    ) {
        if (AbilityEffectPolicy.blockDestruction(level)
                == AbilityEffectPolicy.Decision.DENY) return false;
        if (breaker == null) return true;
        var restricted = breaker.blockActionRestricted(
                level,
                pos,
                breaker.gameMode.getGameModeForPlayer()
        ) || state.getBlock() instanceof GameMasterBlock && !breaker.canUseGameMasterBlocks();
        var event = new BreakBlockEvent(level, pos, state, breaker);
        event.setCanceled(restricted);
        NeoForge.EVENT_BUS.post(event);
        return !event.isCanceled();
    }

    public static void attackEntitiesAlongPath(Level level, Vec3 start, Vec3 end, float radius, DamageSource damageSource, float damage) {
        attackEntitiesAlongPath(level, start, end, radius, damageSource, damage, null);
    }

    public static void attackEntitiesAlongPath(
            Level level,
            Vec3 start,
            Vec3 end,
            float radius,
            DamageSource damageSource,
            float damage,
            @Nullable Entity excludedEntity
    ) {
        if (!(level instanceof ServerLevel serverLevel)) return;

        var path = end.subtract(start);
        var length = path.length();
        var direction = length > 1.0E-12
                ? path.scale(1.0 / length)
                : new Vec3(0.0, 1.0, 0.0);
        for (var entity : ViewTargetScanner.scan(
                serverLevel,
                excludedEntity,
                Entity.class,
                start,
                direction,
                length,
                ViewTargetScanner.inflatedAabbSegment(radius),
                e -> e != excludedEntity
                        && e.isAlive()
                        && e.getType() != EntityTypes.HIGH_SPEED_ELECTRON_BEAM.get()
        )) {
            org.academy.api.server.entity.ShieldSuppressionService.observeDamage(entity, damageSource,
                    () -> entity.hurtServer(serverLevel, damageSource, damage));
        }
    }

    private static double getIntersectionT(Vec3 start, Vec3 end, AABB aabb) {
        return getIntersectionTPrimitive(start.x, start.y, start.z, end.x, end.y, end.z, aabb.minX, aabb.minY, aabb.minZ, aabb.maxX, aabb.maxY, aabb.maxZ);
    }

    /**
     * Slab method for Ray-AABB intersection.
     * Calculates the entry time 't' along the ray direction.
     */
    private static double getIntersectionTPrimitive(double startX, double startY, double startZ, double endX, double endY, double endZ, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        var dirX = endX - startX;
        var dirY = endY - startY;
        var dirZ = endZ - startZ;

        var tMin = 0.0;
        var tMax = 1.0;

        // X Axis meow
        tMin = Math.max(tMin, getAxisEntryT(startX, dirX, minX, maxX));
        tMax = Math.min(tMax, getAxisExitT(startX, dirX, minX, maxX));

        // Y Axis meow
        tMin = Math.max(tMin, getAxisEntryT(startY, dirY, minY, maxY));
        tMax = Math.min(tMax, getAxisExitT(startY, dirY, minY, maxY));

        // Z Axis meow
        tMin = Math.max(tMin, getAxisEntryT(startZ, dirZ, minZ, maxZ));
        tMax = Math.min(tMax, getAxisExitT(startZ, dirZ, minZ, maxZ));

        if (tMin > tMax) return Double.MAX_VALUE;

        return tMin;
    }

    private static double getAxisEntryT(double start, double dir, double min, double max) {
        if (Math.abs(dir) < 1.0E-7)
            // Parallel and outside: Entry is +Infinity (forces failure)
            // Parallel and inside: Entry is -Infinity (no constraint)
            return (start < min || start > max) ? Double.MAX_VALUE : -Double.MAX_VALUE;
        var invDir = 1.0 / dir;
        return Math.min((min - start) * invDir, (max - start) * invDir);
    }

    private static double getAxisExitT(double start, double dir, double min, double max) {
        if (Math.abs(dir) < 1.0E-7)
            // Parallel and outside: Exit is -Infinity (forces failure)
            // Parallel and inside: Exit is +Infinity (no constraint)
            return (start < min || start > max) ? -Double.MAX_VALUE : Double.MAX_VALUE;
        var invDir = 1.0 / dir;
        return Math.max((min - start) * invDir, (max - start) * invDir);
    }

    // Context object to avoid passing 10+ arguments meow
    private record BlockCollectionContext(
            Level level, Vec3 start, Vec3 end, float radius, int miningLevel, boolean canBlock,
            boolean includeFluids,
            List<BlockPos> breakable, List<BlockPos> unbreakable,
            LongOpenHashSet visited, BlockPos.MutableBlockPos mutablePos
    ) {
    }

    private record RemovedBlock(BlockPos pos, Block block) {
    }

    @FunctionalInterface
    public interface BlockDropHandler {
        boolean drop(
                ServerLevel level,
                BlockPos pos,
                BlockState state,
                @Nullable BlockEntity blockEntity,
                ServerPlayer breaker
        );
    }
}
