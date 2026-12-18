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

final class ChunkRegionSwap {
    private ChunkRegionSwap() {
    }

    record Result(int entitiesMoved, List<ServerPlayer> playersMoved, CompletableFuture<Void> lightingTask) {
        boolean movedPlayers() {
            return !playersMoved.isEmpty();
        }
    }

    static Result apply(ServerLevel level, LevelChunk chunkA, LevelChunk chunkB,
                        ChunkLeapRegion regionA, ChunkLeapRegion regionB, boolean movePlayers) {
        return apply(level, chunkA, chunkB, regionA, regionB, movePlayers, null);
    }

    static Result apply(ServerLevel level, LevelChunk chunkA, LevelChunk chunkB,
                        ChunkLeapRegion regionA, ChunkLeapRegion regionB, boolean movePlayers, ServerPlayer actor) {
        if (chunkA == chunkB) return new Result(0, List.of(), CompletableFuture.completedFuture(null));
        return applyBatch(level, level, List.of(new Pair(chunkA, chunkB)), movePlayers, actor);
    }

    static Result applyAcrossLevels(ServerLevel levelA, LevelChunk chunkA,
                                    ServerLevel levelB, LevelChunk chunkB,
                                    ChunkLeapRegion regionA, ChunkLeapRegion regionB, boolean movePlayers) {
        return applyAcrossLevels(levelA, chunkA, levelB, chunkB, regionA, regionB, movePlayers, null);
    }

    static Result applyAcrossLevels(ServerLevel levelA, LevelChunk chunkA,
                                    ServerLevel levelB, LevelChunk chunkB,
                                    ChunkLeapRegion regionA, ChunkLeapRegion regionB, boolean movePlayers, ServerPlayer actor) {
        var band = ChunkVerticalBand.overlap(levelA, levelB);
        if (band.isEmpty()) return new Result(0, List.of(), CompletableFuture.completedFuture(null));
        return applyBatch(levelA, levelB, List.of(new Pair(chunkA, chunkB)), movePlayers, actor);
    }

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
                             boolean movePlayers, ServerPlayer actor) {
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

        for (var pos : List.copyOf(chunk.getBlockEntities().keySet())) {
            if (band.contains(pos.getY())) chunk.removeBlockEntity(pos);
        }
    }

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

        for (var entry : chunk.getHeightmaps()) Arrays.fill(entry.getValue().getRawData(), 0L);
        Heightmap.primeHeightmaps(chunk, existingHeightmapTypes(chunk));
    }

    private static EnumSet<Heightmap.Types> existingHeightmapTypes(LevelChunk chunk) {
        var types = EnumSet.noneOf(Heightmap.Types.class);
        for (var entry : chunk.getHeightmaps()) {
            types.add(entry.getKey());
        }
        if (types.isEmpty()) types.add(Heightmap.Types.WORLD_SURFACE);
        return types;
    }

    static BlockPos deltaFor(ChunkPos entityChunk, ChunkPos chunkA, ChunkPos chunkB,
                             BlockPos deltaAtoB, BlockPos deltaBtoA) {
        if (entityChunk.equals(chunkA)) return deltaAtoB;
        if (entityChunk.equals(chunkB)) return deltaBtoA;
        return BlockPos.ZERO;
    }

    private static void collectEntities(ServerLevel level, ChunkPos chunkPos, ChunkVerticalBand band,
                                        List<Entity> entities, List<ServerPlayer> players,
                                        boolean movePlayers) {
        var aabb = new AABB(chunkPos.getMinBlockX(), band.minBlockY(), chunkPos.getMinBlockZ(),
                chunkPos.getMaxBlockX() + 1.0, band.maxBlockY() + 1.0, chunkPos.getMaxBlockZ() + 1.0);
        for (var entity : level.getEntitiesOfClass(Entity.class, aabb, candidate -> !candidate.isRemoved())) {

            if (!chunkPos.equals(entity.chunkPosition())) continue;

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

    private static net.minecraft.world.phys.Vec3 clampY(net.minecraft.world.phys.Vec3 position,
                                                         ServerLevel level) {
        var minY = level.getMinY();
        var maxY = level.getMaxY() - 1.0;
        if (position.y >= minY && position.y <= maxY) return position;
        return new net.minecraft.world.phys.Vec3(position.x, Math.clamp(position.y, minY, maxY), position.z);
    }

    static void resend(ServerLevel level, LevelChunk chunk) {
        var lightEngine = level.getLightEngine();
        var packet = new ClientboundLevelChunkWithLightPacket(chunk, lightEngine, null, null);
        for (var player : level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false)) {
            player.connection.send(packet);
        }
    }

}
