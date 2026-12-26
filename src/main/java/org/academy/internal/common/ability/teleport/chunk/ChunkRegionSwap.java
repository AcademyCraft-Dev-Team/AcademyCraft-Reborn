package org.academy.internal.common.ability.teleport.chunk;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructureTeleports;
import org.academy.api.common.wireless.WirelessNode;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.internal.common.ability.teleport.TeleportDevices;
import org.academy.internal.common.ability.teleport.targeting.TeleportSafety;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.world.level.block.entity.MultiBlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Atomic exchange of one or more chunk pairs for 区块跃迁, same-dimension or across dimensions.
 *
 * <p>Whole {@link LevelChunkSection} objects carry the block and biome payload. Within one level the
 * section arrays are exchanged by reference — O(sections), never block by block, because a chunk holds
 * 65536 blocks and calling {@code setBlockState} per block would fire that many neighbour updates and
 * client packets. Across levels the arrays have different vertical layouts, so the overlapping
 * absolute-Y band is exchanged through a byte round-trip instead (see {@link ChunkVerticalBand}).
 *
 * <p>Moving block payloads is only the first half. Block entities, entity positions, heightmaps,
 * sky-light columns and lighting all refer either to the old coordinates or the old neighbours, so each
 * is relocated or rebuilt explicitly. Each chunk is then re-sent as a single whole-chunk packet rather
 * than a per-block storm.
 */
final class ChunkRegionSwap {
    private ChunkRegionSwap() {
    }

    /**
     * Outcome of a pair swap.
     *
     * <p>Carries the moved players themselves, not just a count: a player who rode a chunk into new terrain
     * needs its client resynced afterwards, and only the swap knows who that was.
     */
    record Result(int entitiesMoved, List<ServerPlayer> playersMoved, CompletableFuture<Void> lightingTask) {
        boolean movedPlayers() {
            return !playersMoved.isEmpty();
        }
    }

    // ---------------------------------------------------------------- same dimension

    /**
     * Swaps the contents of two chunks in the same level: every section moves.
     *
     * @param movePlayers when true, players standing inside either chunk are moved with it
     */
    static Result apply(ServerLevel level, LevelChunk chunkA, LevelChunk chunkB,
                        ChunkLeapRegion regionA, ChunkLeapRegion regionB, boolean movePlayers) {
        return apply(level, chunkA, chunkB, regionA, regionB, movePlayers, null);
    }

    static Result apply(ServerLevel level, LevelChunk chunkA, LevelChunk chunkB,
                        ChunkLeapRegion regionA, ChunkLeapRegion regionB, boolean movePlayers, @Nullable ServerPlayer actor) {
        if (chunkA == chunkB) return new Result(0, List.of(), CompletableFuture.completedFuture(null));
        return applyBatch(level, level, List.of(new Pair(chunkA, chunkB)), movePlayers, actor);
    }

    /**
     * Swaps the overlapping absolute-Y band of two chunks in different levels.
     *
     * <p>Sections outside the band have no counterpart in the other dimension, so they keep their
     * original content. Because the band is a property of the two levels rather than of the chunk
     * contents, this is still self-inverse: swapping the same pair twice restores both chunks.
     */
    static Result applyAcrossLevels(ServerLevel levelA, LevelChunk chunkA,
                                    ServerLevel levelB, LevelChunk chunkB,
                                    ChunkLeapRegion regionA, ChunkLeapRegion regionB, boolean movePlayers) {
        return applyAcrossLevels(levelA, chunkA, levelB, chunkB, regionA, regionB, movePlayers, null);
    }

    static Result applyAcrossLevels(ServerLevel levelA, LevelChunk chunkA,
                                    ServerLevel levelB, LevelChunk chunkB,
                                    ChunkLeapRegion regionA, ChunkLeapRegion regionB, boolean movePlayers, @Nullable ServerPlayer actor) {
        var band = ChunkVerticalBand.overlap(levelA, levelB);
        if (band.isEmpty()) return new Result(0, List.of(), CompletableFuture.completedFuture(null));
        return applyBatch(levelA, levelB, List.of(new Pair(chunkA, chunkB)), movePlayers, actor);
    }

    // ---------------------------------------------------------------- shared pipeline

    record Pair(LevelChunk a, LevelChunk b) {
        BlockPos delta() {
            return new BlockPos(b.getPos().getMinBlockX() - a.getPos().getMinBlockX(), 0,
                    b.getPos().getMinBlockZ() - a.getPos().getMinBlockZ());
        }

        boolean hasDevices(ChunkVerticalBand band) {
            for (var chunk : List.of(a, b)) {
                for (var pos : chunk.getBlockEntitiesPos()) {
                    if (!band.contains(pos.getY())) continue;
                    var entity = chunk.getBlockEntity(pos);
                    if (entity instanceof MultiBlockEntity || entity instanceof WirelessUser
                            || entity instanceof WirelessNode) return true;
                }
            }
            return false;
        }
    }

    record Plan(ChunkVerticalBand band, BlockPos delta, TeleportDevices devices,
                List<StructureTeleports.Request> structures) {}

    static Plan plan(ServerLevel levelA, ServerLevel levelB, List<Pair> pairs) {
        var band = ChunkVerticalBand.overlap(levelA, levelB);
        var delta = pairs.getFirst().delta();
        var devices = new TeleportDevices();
        var structures = new ArrayList<StructureTeleports.Request>();
        for (var pair : pairs) {
            if (!delta.equals(pair.delta())) throw new IllegalArgumentException("Inconsistent chunk offsets");
            collectDevices(devices, levelA, pair.a, levelB, delta, band);
            collectDevices(devices, levelB, pair.b, levelA, delta.multiply(-1), band);
            structures.addAll(ChunkStructureSwap.plan(levelA, pair.a.getPos(), levelB, pair.b.getPos(), band,
                    Vec3.atLowerCornerOf(delta)));
        }
        if (structures.size() > 8) throw new ChunkStructureSwap.Refusal("chunk_leap.reason.structure_budget");
        devices.validate();
        return new Plan(band, delta, devices, structures);
    }

    private static void collectDevices(TeleportDevices devices, ServerLevel from, LevelChunk chunk,
                                       ServerLevel to, BlockPos delta, ChunkVerticalBand band) {
        for (var pos : chunk.getBlockEntitiesPos()) {
            if (!band.contains(pos.getY())) continue;
            var entity = chunk.getBlockEntity(pos);
            if (entity == null) throw new IllegalArgumentException("Missing block entity at " + pos);
            devices.include(from, entity, to, pos.offset(delta), entity.getBlockState());
        }
    }

    private record Snapshot(Pair pair, LevelChunkSection[] sectionsA, LevelChunkSection[] sectionsB,
                            Map<BlockPos, CompoundTag> a, Map<BlockPos, CompoundTag> b) {
        void restoreTerrain(ChunkVerticalBand band) {
            detachBlockEntities(pair.a, band);
            detachBlockEntities(pair.b, band);
            System.arraycopy(sectionsA, 0, pair.a.getSections(), 0, sectionsA.length);
            System.arraycopy(sectionsB, 0, pair.b.getSections(), 0, sectionsB.length);
            rebuildHeightmaps(pair.a);
            rebuildHeightmaps(pair.b);
        }
    }

    static Result applyBatch(ServerLevel levelA, ServerLevel levelB, List<Pair> pairs,
                             boolean movePlayers, @Nullable ServerPlayer actor) {
        var plan = plan(levelA, levelB, pairs);
        var band = plan.band;
        var deltaAtoB = plan.delta;
        var deltaBtoA = deltaAtoB.multiply(-1);
        var structureTerrain = ChunkStructureSwap.captureTerrain(levelA, plan.structures);

        var snapshots = new ArrayList<Snapshot>();
        var entitiesA = new ArrayList<Entity>();
        var entitiesB = new ArrayList<Entity>();
        var playersA = new ArrayList<ServerPlayer>();
        var playersB = new ArrayList<ServerPlayer>();
        for (var pair : pairs) {
            snapshots.add(new Snapshot(pair, pair.a.getSections().clone(), pair.b.getSections().clone(),
                    snapshotBlockEntities(pair.a, levelA, band),
                    snapshotBlockEntities(pair.b, levelB, band)));
            collectEntities(levelA, pair.a.getPos(), band, entitiesA, playersA, movePlayers);
            collectEntities(levelB, pair.b.getPos(), band, entitiesB, playersB, movePlayers);
        }

        // All linked blocks must exist at their final positions before reconnecting a single endpoint.
        int started = 0;
        try {
            for (var pair : pairs) {
                started++;
                exchange(levelA, levelB, pair, band);
            }
            for (var snapshot : snapshots) {
                restoreBlockEntities(snapshot.pair.b, levelB, snapshot.a, deltaAtoB, plan.devices);
                restoreBlockEntities(snapshot.pair.a, levelA, snapshot.b, deltaBtoA, plan.devices);
            }
            plan.devices.commit();
            ChunkStructureSwap.move(levelA, actor, plan.structures, structureTerrain);
        } catch (RuntimeException refused) {
            var touched = snapshots.subList(0, started);
            for (var snapshot : touched) snapshot.restoreTerrain(band);
            for (var snapshot : touched) {
                restoreBlockEntities(snapshot.pair.a, levelA, snapshot.a, BlockPos.ZERO, null);
                restoreBlockEntities(snapshot.pair.b, levelB, snapshot.b, BlockPos.ZERO, null);
            }
            plan.devices.rollback();
            throw refused;
        }

        var lighting = new ArrayList<CompletableFuture<Void>>();
        for (var pair : pairs) {
            pair.a.markUnsaved();
            pair.b.markUnsaved();
            lighting.add(refreshLighting(levelA, pair.a));
            lighting.add(refreshLighting(levelB, pair.b));
        }

        // Move entities, then players, so riders land on terrain that already exists.
        var moved = 0;
        var movedPlayers = new LinkedHashSet<ServerPlayer>();
        for (var entity : entitiesA) {
            if (teleportRelative(levelB, entity, deltaAtoB, movedPlayers)) moved++;
        }
        for (var entity : entitiesB) {
            if (teleportRelative(levelA, entity, deltaBtoA, movedPlayers)) moved++;
        }
        for (var player : playersA) {
            movePlayer(levelB, player, deltaAtoB, movedPlayers);
        }
        for (var player : playersB) {
            movePlayer(levelA, player, deltaBtoA, movedPlayers);
        }

        return new Result(moved, List.copyOf(movedPlayers), CompletableFuture.allOf(lighting.toArray(CompletableFuture[]::new)));
    }

    private static void exchange(ServerLevel levelA, ServerLevel levelB, Pair pair, ChunkVerticalBand band) {
        detachBlockEntities(pair.a, band);
        detachBlockEntities(pair.b, band);
        if (levelA == levelB) {
            swapSectionArrays(pair.a, pair.b);
            swapHeightmaps(pair.a, pair.b);
        } else {
            exchangeSectionBytes(levelA, pair.a, levelB, pair.b, band);
            rebuildHeightmaps(pair.a);
            rebuildHeightmaps(pair.b);
        }
    }

    // ---------------------------------------------------------------- section payload

    /** Same-level fast path: exchange whole section objects between the two arrays. */
    private static void swapSectionArrays(LevelChunk chunkA, LevelChunk chunkB) {
        LevelChunkSection[] sectionsA = chunkA.getSections();
        LevelChunkSection[] sectionsB = chunkB.getSections();
        var count = Math.min(sectionsA.length, sectionsB.length);
        for (var i = 0; i < count; i++) {
            var swap = sectionsA[i];
            sectionsA[i] = sectionsB[i];
            sectionsB[i] = swap;
        }
    }

    /**
     * Cross-level path: exchange section content through a byte round-trip over the shared band.
     *
     * <p>Section objects cannot be shared between levels (their palette factories differ), so the
     * payload is decoded into copies so rollback can restore the original section references even if a
     * palette fails halfway through the exchange. {@code recalcBlockCounts()} is required afterwards:
     * the wire format carries only the block and fluid counts, so the random-tick counters would
     * otherwise keep the previous section's values.
     */
    private static void exchangeSectionBytes(ServerLevel levelA, LevelChunk chunkA, ServerLevel levelB,
                                             LevelChunk chunkB, ChunkVerticalBand band) {
        var bufferA = new FriendlyByteBuf(Unpooled.buffer(8192));
        var bufferB = new FriendlyByteBuf(Unpooled.buffer(8192));
        try {
            for (var sectionY = band.minSectionY(); sectionY <= band.maxSectionY(); sectionY++) {
                var indexA = ChunkVerticalBand.sectionIndex(levelA, sectionY);
                var indexB = ChunkVerticalBand.sectionIndex(levelB, sectionY);
                var sectionsA = chunkA.getSections();
                var sectionsB = chunkB.getSections();
                if (indexA < 0 || indexA >= sectionsA.length) continue;
                if (indexB < 0 || indexB >= sectionsB.length) continue;
                var sectionA = sectionsA[indexA].copy();
                var sectionB = sectionsB[indexB].copy();

                bufferA.clear();
                sectionA.write(bufferA);
                bufferB.clear();
                sectionB.write(bufferB);

                bufferB.readerIndex(0);
                sectionA.read(bufferB);
                bufferA.readerIndex(0);
                sectionB.read(bufferA);

                sectionA.recalcBlockCounts();
                sectionB.recalcBlockCounts();
                sectionsA[indexA] = sectionA;
                sectionsB[indexB] = sectionB;
            }
        } finally {
            bufferA.release();
            bufferB.release();
        }
    }

    // ---------------------------------------------------------------- block entities

    /**
     * Captures block entities whose position is inside {@code band}, keyed by absolute position.
     *
     * <p>{@code saveWithFullMetadata} also records x/y/z, but {@link BlockEntity#loadStatic} takes the
     * position as an argument, so restoring at relocated coordinates is what actually moves them.
     */
    private static Map<BlockPos, CompoundTag> snapshotBlockEntities(LevelChunk chunk, ServerLevel level,
                                                                    ChunkVerticalBand band) {
        var result = new HashMap<BlockPos, CompoundTag>();
        var registryAccess = level.registryAccess();
        for (var entry : chunk.getBlockEntities().entrySet()) {
            if (!band.contains(entry.getKey().getY())) continue;
            result.put(entry.getKey().immutable(), entry.getValue().saveWithFullMetadata(registryAccess));
        }
        return result;
    }

    private static void detachBlockEntities(LevelChunk chunk, ChunkVerticalBand band) {
        // A Nether exchange must leave underground Overworld containers and their tickers intact.
        for (var pos : List.copyOf(chunk.getBlockEntities().keySet())) {
            if (band.contains(pos.getY())) chunk.removeBlockEntity(pos);
        }
    }

    /**
     * Rebuilds captured block entities inside {@code chunk}, shifted by {@code delta}.
     *
     * <p>The shift is essential: after the payload exchange this chunk holds the other region's blocks,
     * so a block entity must be recreated where its block now sits, not where it came from.
     */
    private static void restoreBlockEntities(LevelChunk chunk, ServerLevel level,
                                             Map<BlockPos, CompoundTag> tags, BlockPos delta,
                                             @Nullable TeleportDevices devices) {
        var registryAccess = level.registryAccess();
        for (var entry : tags.entrySet()) {
            var pos = entry.getKey().offset(delta);
            var state = chunk.getBlockState(pos);
            var blockEntity = BlockEntity.loadStatic(pos, state, entry.getValue(), registryAccess);
            if (blockEntity == null) throw new IllegalStateException("Cannot restore block entity at " + pos);
            if (devices != null) devices.restore(level, blockEntity);
            chunk.addAndRegisterBlockEntity(blockEntity);
        }
    }

    // ---------------------------------------------------------------- derived state

    /**
     * Recomputes lighting for one chunk whose contents just moved.
     *
     * <p>Direct section replacement bypasses the updates that tell the light engine whether a section is
     * empty. Toggling {@code setLightEnabled} does not clear that state or its stored light layers, so later
     * propagation can address a missing layer and crash a worker. This mirrors vanilla's chunk-status reset,
     * then runs its normal initialize-and-light chain so section state and stored light are rebuilt together.
     *
     * <p>The returned future completes only after the chunk is safe to send to clients.
     */
    static CompletableFuture<Void> refreshLighting(ServerLevel level, LevelChunk chunk) {
        chunk.initializeLightSources();
        chunk.setLightCorrect(false);
        var lightEngine = level.getChunkSource().getLightEngine();
        var pos = chunk.getPos();

        lightEngine.retainData(pos, false);
        lightEngine.setLightEnabled(pos, false);
        for (var sectionY = lightEngine.getMinLightSection();
             sectionY < lightEngine.getMaxLightSection(); sectionY++) {
            var sectionPos = SectionPos.of(pos, sectionY);
            lightEngine.queueSectionData(LightLayer.BLOCK, sectionPos, null);
            lightEngine.queueSectionData(LightLayer.SKY, sectionPos, null);
        }
        for (var sectionY = level.getMinSectionY(); sectionY <= level.getMaxSectionY(); sectionY++) {
            lightEngine.updateSectionStatus(SectionPos.of(pos, sectionY), true);
        }

        return lightEngine.initializeLight(chunk, false)
                .thenCompose(initialized -> lightEngine.lightChunk(initialized, false))
                .thenAccept(ignored -> {
                });
    }

    /** Whole columns carry their heightmaps, including the rain ceiling, into the first chunk packet. */
    private static void swapHeightmaps(LevelChunk a, LevelChunk b) {
        var types = existingHeightmapTypes(a);
        if (!types.equals(existingHeightmapTypes(b))) {
            rebuildHeightmaps(a);
            rebuildHeightmaps(b);
            return;
        }
        for (var type : types) {
            var left = a.getOrCreateHeightmapUnprimed(type).getRawData();
            var right = b.getOrCreateHeightmapUnprimed(type).getRawData();
            for (var i = 0; i < left.length; i++) {
                var value = left[i];
                left[i] = right[i];
                right[i] = value;
            }
        }
    }

    private static void rebuildHeightmaps(LevelChunk chunk) {
        // Priming only writes columns in which a matching block exists.
        for (var entry : chunk.getHeightmaps()) Arrays.fill(entry.getValue().getRawData(), 0L);
        Heightmap.primeHeightmaps(chunk, existingHeightmapTypes(chunk));
    }

    /**
     * The heightmap types {@code chunk} already tracks.
     *
     * <p>These are the ones worldgen and gameplay primed for it; re-priming exactly those keeps the
     * column scan to one pass over the types that are actually queried.
     */
    private static EnumSet<Heightmap.Types> existingHeightmapTypes(LevelChunk chunk) {
        var types = EnumSet.noneOf(Heightmap.Types.class);
        for (var entry : chunk.getHeightmaps()) {
            types.add(entry.getKey());
        }
        if (types.isEmpty()) types.add(Heightmap.Types.WORLD_SURFACE);
        return types;
    }

    // ---------------------------------------------------------------- entities

    /**
     * Pure decision: which offset moves an entity standing in {@code entityChunk} to its paired cell.
     *
     * <p>Extracted so the mapping can be unit-tested without a live world. Returns {@link BlockPos#ZERO}
     * when the entity is in neither chunk, so callers skip it instead of relocating it wrongly.
     */
    static BlockPos deltaFor(ChunkPos entityChunk, ChunkPos chunkA, ChunkPos chunkB,
                             BlockPos deltaAtoB, BlockPos deltaBtoA) {
        if (entityChunk.equals(chunkA)) return deltaAtoB;
        if (entityChunk.equals(chunkB)) return deltaBtoA;
        return BlockPos.ZERO;
    }

    /** Collects entities in {@code chunkPos} that stand inside {@code band}. */
    private static void collectEntities(ServerLevel level, ChunkPos chunkPos, ChunkVerticalBand band,
                                        List<Entity> entities, List<ServerPlayer> players,
                                        boolean movePlayers) {
        var aabb = new AABB(chunkPos.getMinBlockX(), band.minBlockY(), chunkPos.getMinBlockZ(),
                chunkPos.getMaxBlockX() + 1.0, band.maxBlockY() + 1.0, chunkPos.getMaxBlockZ() + 1.0);
        for (var entity : level.getEntitiesOfClass(Entity.class, aabb, candidate -> !candidate.isRemoved())) {
            // A bounding box can straddle two pairs. Only the chunk holding its origin owns the move.
            if (!chunkPos.equals(entity.chunkPosition())) continue;
            // Passengers travel with their root vehicle; moving one alone would orphan the rest.
            if (entity.getVehicle() != null) continue;
            if (entity instanceof ServerPlayer player) {
                if (movePlayers && !player.isSpectator()) players.add(player);
            } else if (movePlayers || !entity.isVehicle() || entity.countPlayerPassengers() == 0) {
                entities.add(entity);
            }
        }
    }

    private static boolean teleportRelative(ServerLevel destinationLevel, Entity entity, BlockPos delta,
                                            Set<ServerPlayer> movedPlayers) {
        if (delta.equals(BlockPos.ZERO) && entity.level() == destinationLevel) return false;
        if (EntityMotionGuard.shouldBlockTeleport(entity)) return false;
        var target = clampY(entity.position().add(delta.getX(), delta.getY(), delta.getZ()), destinationLevel);
        return ChunkLeapTravel.move(entity, destinationLevel, target, false, movedPlayers) != null;
    }

    private static void movePlayer(ServerLevel destinationLevel, ServerPlayer player, BlockPos delta,
                                   Set<ServerPlayer> movedPlayers) {
        if (delta.equals(BlockPos.ZERO) && player.level() == destinationLevel) return;
        var target = clampY(player.position().add(delta.getX(), delta.getY(), delta.getZ()), destinationLevel);
        var safe = TeleportSafety.findSafe(player, destinationLevel, target);
        var destination = safe != null ? safe : target;
        if (ChunkLeapTravel.move(player, destinationLevel, destination, true, movedPlayers) != null) {
            player.resetFallDistance();
        }
    }

    /** Keeps a relocated position inside the destination level's vertical bounds. */
    private static net.minecraft.world.phys.Vec3 clampY(net.minecraft.world.phys.Vec3 position,
                                                         ServerLevel level) {
        var minY = level.getMinY();
        var maxY = level.getMaxY() - 1.0;
        if (position.y >= minY && position.y <= maxY) return position;
        return new net.minecraft.world.phys.Vec3(position.x, Math.clamp(position.y, minY, maxY), position.z);
    }

    // ---------------------------------------------------------------- resend

    /** Sends the whole chunk (blocks + light) as one packet per tracking player. */
    static void resend(ServerLevel level, LevelChunk chunk) {
        var lightEngine = level.getLightEngine();
        var packet = new ClientboundLevelChunkWithLightPacket(chunk, lightEngine, null, null);
        for (var player : level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false)) {
            player.connection.send(packet);
        }
    }

}
