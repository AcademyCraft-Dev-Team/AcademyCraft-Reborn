package org.academy.internal.common.ability.teleport.chunk;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureTeleports;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.spatial.SpatialTransferProtection;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.teleport.TeleportDevices;
import org.academy.internal.common.ability.teleport.map.ChunkMapViewService;
import org.academy.internal.common.ability.teleport.map.MapTileBuilder;
import org.academy.internal.common.ability.teleport.skills.lv5.ChunkLeap;
import org.academy.internal.common.ability.teleport.targeting.TeleportSafety;
import org.academy.internal.common.ability.teleport.targeting.TeleportStructures;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.structure.teleport.StructureTeleportMath;
import org.academy.internal.common.structure.upgrade.control.TranslationSweep;
import org.academy.internal.common.util.ServerHost;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@EventBusSubscriber
public final class ChunkSwapService {

    public static final int MAX_SWAP_CHUNKS = 9;

    private static final long SWAP_TIME_BUDGET_MS = 4L;

    private static final int CARRIER_RESYNC_STEP_TICKS = 5;

    private static final int CARRIER_RESYNC_PASSES = 2;

    private static final int CARRIER_RESYNC_RADIUS = 1;
    private static final List<ActiveSwap> ACTIVE_SWAPS = new ArrayList<>();
    private static final ArrayDeque<CarrierResync> CARRIER_RESYNCS = new ArrayDeque<>();
    private static final Map<UUID, String> ENTITY_PRELOADS = new ConcurrentHashMap<>();
    private static final Map<UUID, StreamedView> STREAMED = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> GOD_VIEW_GENERATIONS = new ConcurrentHashMap<>();

    private ChunkSwapService() {
    }

    public static void onSwapRequest(@Nullable ServerPlayer player, ChunkLeapPackets.@Nullable SwapRequestPacket packet) {
        if (player == null || packet == null) return;
        var skill = Skills.CHUNK_LEAP.get();
        var server = ServerHost.server(player.serverLevel());
        if (server == null) return;

        var source = packet.source();
        var target = packet.target();
        var failReason = validate(source, target, server);
        if (failReason != null) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.SwapResultPacket(
                    packet.opId(), false, failReason, List.of()));
            return;
        }

        var levelA = server.getLevel(source.dimension());
        var levelB = server.getLevel(target.dimension());
        if (levelA == null || levelB == null) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.SwapResultPacket(
                    packet.opId(), false, "chunk_leap.reason.dimension_missing", List.of()));
            return;
        }

        var ownerA = ChunkTicketLeaseManager.preloadOwner(player.getUUID()) + ":a";
        var ownerB = ChunkTicketLeaseManager.preloadOwner(player.getUUID()) + ":b";
        if (ChunkTicketLeaseManager.hasLease(ownerA) || ChunkTicketLeaseManager.hasLease(ownerB)) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.SwapResultPacket(
                    packet.opId(), false, "chunk_leap.reason.busy", List.of()));
            return;
        }
        var boundsA = source.bounds();
        var loadA = ChunkTicketLeaseManager.loadSelection(levelA, ownerA, source);
        var loadB = ChunkTicketLeaseManager.loadSelection(levelB, ownerB, target);
        var total = source.count();

        sendPreload(player, packet.opId(), boundsA, 0, total, false);
        runAfterPreload(player, CompletableFuture.allOf(loadA, loadB), () -> {
            sendPreload(player, packet.opId(), boundsA, total, total, true);
            commit(player, skill, packet, source, target, levelA, levelB);
        }, () -> {
            releasePreloadLeases(player);
            if (!player.isRemoved() && !player.hasDisconnected()) {
                MisakaNetworkServer.send(player, new ChunkLeapPackets.SwapResultPacket(
                        packet.opId(), false, "chunk_leap.reason.load_failed", List.of()));
            }
        });
    }

    private static void commit(ServerPlayer player, ChunkLeap skill, ChunkLeapPackets.SwapRequestPacket packet,
                               ChunkLeapSelection source, ChunkLeapSelection target,
                               ServerLevel levelA, ServerLevel levelB) {
        if (player.isRemoved() || player.hasDisconnected()) {
            releasePreloadLeases(player);
            return;
        }
        int structureCount = 0;
        var batches = new ArrayList<List<Integer>>();
        try {
            var band = ChunkVerticalBand.overlap(levelA, levelB);
            var linked = new ArrayList<Integer>();
            for (int index = 0; index < source.count(); index++) {
                var pair = loadPair(levelA, levelB, source, target, index);
                if (pair.hasDevices(band)) linked.add(index);
                else batches.add(List.of(index));
            }

            if (!linked.isEmpty()) batches.addFirst(linked);
            for (var batch : batches) {
                var pairs = batch.stream().map(i -> loadPair(levelA, levelB, source, target, i)).toList();
                structureCount += ChunkRegionSwap.plan(levelA, levelB, pairs).structures().size();
            }
        } catch (RuntimeException refused) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.SwapResultPacket(packet.opId(), false,
                    structureRefusalReason(refused), List.of()));
            releasePreloadLeases(player);
            return;
        }
        var entityCount = countEntities(levelA, source) + countEntities(levelB, target) + structureCount;
        var movePlayers = packet.movePlayers();

        var charged = skill.executeSwap(player, source.count(), entityCount, () -> {
        });
        if (charged) {
            ACTIVE_SWAPS.add(new ActiveSwap(player, packet.opId(), levelA, levelB,
                    source, target, batches, movePlayers));
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 9);
        } else {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.SwapResultPacket(
                    packet.opId(), false, "chunk_leap.reason.cost", List.of()));
            releasePreloadLeases(player);
        }
    }

    private static ChunkRegionSwap.Pair loadPair(ServerLevel levelA, ServerLevel levelB, ChunkLeapSelection source,
                                                 ChunkLeapSelection target, int index) {
        var a = source.chunkAt(index);
        var b = target.chunkAt(index);
        var chunkA = levelA.getChunkSource().getChunkNow(a.x, a.z);
        var chunkB = levelB.getChunkSource().getChunkNow(b.x, b.z);
        if (chunkA == null || chunkB == null) throw new ChunkStructureSwap.Refusal("chunk_leap.reason.load_failed");
        return new ChunkRegionSwap.Pair(chunkA, chunkB);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        var tick = event.getServer().getTickCount();
        drainCarrierResyncs(tick);
        if (ACTIVE_SWAPS.isEmpty()) return;
        var deadline = Util.getMillis() + SWAP_TIME_BUDGET_MS;
        var iterator = ACTIVE_SWAPS.iterator();
        while (iterator.hasNext()) {
            var swap = iterator.next();
            if (!swap.structureFailure) performSwap(swap, deadline);
            if (swap.structureFailure) {

                swap.cursor = swap.batches.size();
            }
            if (swap.cursor < swap.batches.size()) break;
            if (swap.lightingCompletion == null) {
                swap.lightingCompletion = CompletableFuture.allOf(
                        swap.lightingTasks.toArray(CompletableFuture<?>[]::new));
            }
            if (!swap.lightingCompletion.isDone()) break;
            try {
                swap.lightingCompletion.join();
            } catch (CompletionException exception) {
                iterator.remove();
                AcademyCraft.LOGGER.error("Chunk leap lighting rebuild failed for operation {}", swap.opId,
                        exception.getCause());
                swap.carriedPlayers.forEach(ChunkLeapTravel::terrainSent);
                if (!swap.player.isRemoved() && !swap.player.hasDisconnected()) {
                    MisakaNetworkServer.send(swap.player, new ChunkLeapPackets.SwapResultPacket(
                            swap.opId, false, "chunk_leap.reason.relight_failed", List.of()));
                }
                releasePreloadLeases(swap.player);
                continue;
            }
            iterator.remove();
            var player = swap.player;
            var crossDimension = swap.levelA != swap.levelB;

            for (var carried : swap.carriedPlayers) {
                if (crossDimension) {

                    STREAMED.remove(carried.getUUID());
                    invalidateGodView(carried);
                }
                resyncSurroundings(carried, crossDimension);
                ChunkLeapTravel.terrainSent(carried);
                scheduleCarrierResync(carried, tick, crossDimension);
            }
            resendSwappedChunks(swap);

            ChunkMapViewService.invalidateChunks(swap.levelA, swap.source.bounds());
            ChunkMapViewService.invalidateChunks(swap.levelB, swap.target.bounds());
            if (!player.isRemoved() && !player.hasDisconnected()) {
                if (!swap.structureFailure) SkillSounds.CHUNK_LEAP_SWAP.play(player);
                MisakaNetworkServer.send(player, new ChunkLeapPackets.SwapResultPacket(
                        swap.opId, !swap.structureFailure, swap.structureFailure ? swap.structureFailureReason : "",
                        List.of(swap.source.bounds(), swap.target.bounds())));
            }
            releasePreloadLeases(player);
        }
    }

    private static void performSwap(ActiveSwap swap, long deadline) {
        while (swap.cursor < swap.batches.size()) {
            final ChunkRegionSwap.Result result;
            try {
                var pairs = swap.batches.get(swap.cursor).stream()
                        .map(i -> loadPair(swap.levelA, swap.levelB, swap.source, swap.target, i)).toList();
                result = ChunkRegionSwap.applyBatch(swap.levelA, swap.levelB, pairs, swap.movePlayers, swap.player);
            } catch (RuntimeException refused) {
                swap.structureFailure = true;
                swap.structureFailureReason = structureRefusalReason(refused);
                AcademyCraft.LOGGER.warn("Chunk relocation refused: {}", refused.getMessage());
                return;
            }
            swap.carriedPlayers.addAll(result.playersMoved());
            swap.lightingTasks.add(result.lightingTask());
            swap.cursor++;
            if (Util.getMillis() >= deadline) return;
        }
    }

    private static void resendSwappedChunks(ActiveSwap swap) {
        for (var i = 0; i < swap.source.count(); i++) {
            resendIfLoaded(swap.levelA, swap.source.chunkAt(i));
            resendIfLoaded(swap.levelB, swap.target.chunkAt(i));
        }
    }

    private static void resendIfLoaded(ServerLevel level, ChunkPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
        if (chunk != null) {
            ChunkRegionSwap.resend(level, chunk);
        }
    }

    private static void scheduleCarrierResync(@Nullable ServerPlayer player, long tick, boolean resetCacheCenter) {
        if (player == null) return;
        var dimension = player.serverLevel().dimension();
        for (var pass = 1; pass <= CARRIER_RESYNC_PASSES; pass++) {
            CARRIER_RESYNCS.add(new CarrierResync(player, dimension, resetCacheCenter,
                    tick + (long) CARRIER_RESYNC_STEP_TICKS * pass));
        }
    }

    private static void drainCarrierResyncs(long tick) {
        if (CARRIER_RESYNCS.isEmpty()) return;
        var iterator = CARRIER_RESYNCS.iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (entry.dueTick() > tick) continue;
            iterator.remove();
            if (!entry.player().serverLevel().dimension().equals(entry.dimension())) continue;
            resyncSurroundings(entry.player(), entry.resetCacheCenter());
        }
    }

    private static void resyncSurroundings(ServerPlayer player, boolean resetCacheCenter) {
        if (player.isRemoved() || player.hasDisconnected()) return;
        var level = player.serverLevel();
        var center = player.chunkPosition();
        if (resetCacheCenter) {

            player.connection.send(new ClientboundSetChunkCacheCenterPacket(center.x, center.z));
        }
        for (var pos : carrierResyncOrder(center, CARRIER_RESYNC_RADIUS)) {
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk != null) {
                sendWholeChunk(player, level, chunk);
            }
        }
    }

    static List<ChunkPos> carrierResyncOrder(ChunkPos center, int requestedRadius) {
        var radius = Math.clamp(requestedRadius, 0, CARRIER_RESYNC_RADIUS);
        var side = radius * 2 + 1;
        var result = new ArrayList<ChunkPos>(side * side);
        result.add(center);
        for (var ring = 1; ring <= radius; ring++) {
            for (var dx = -ring; dx <= ring; dx++) {
                for (var dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    result.add(new ChunkPos(center.x + dx, center.z + dz));
                }
            }
        }
        return List.copyOf(result);
    }

    public static void onEntityTeleport(@Nullable ServerPlayer player, ChunkLeapPackets.@Nullable EntityTeleportPacket packet) {
        if (player == null || packet == null) return;
        var skill = Skills.CHUNK_LEAP.get();
        var server = ServerHost.server(player.serverLevel());
        if (server == null) return;

        if (packet.structure() == null) {
            onOrdinaryEntityTeleport(player, skill, server, packet);
            return;
        }
        var op = packet.opId();
        var id = ResourceLocation.tryParse(packet.dimensionId());
        var level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) {
            sendEntityResult(player, op, "chunk_leap.reason.dimension_missing");
            return;
        }
        if (level != player.serverLevel() || !packet.structure().reference().dimension().equals(level.dimension().location())) {
            sendEntityResult(player, op, "chunk_leap.reason.structure_dimension");
            return;
        }
        if (!ChunkMapViewService.advertisedStructure(player, packet.structure())) {
            sendEntityResult(player, op, "chunk_leap.reason.structure_stale");
            return;
        }
        var target = new BlockPos(packet.targetX(), packet.targetY(), packet.targetZ());
        var region = ChunkLeapRegion.ofChunks(level.dimension(), target.getX() >> 4, target.getZ() >> 4, 1, 1);
        var structureRotation = packet.alignDirection() ? TeleportStructures.facing(player.getYRot(), player.getXRot()) : null;
        var requester = player.getUUID();
        var owner = ChunkTicketLeaseManager.preloadOwner(requester) + ":structure:" + UUID.randomUUID();
        if (ENTITY_PRELOADS.putIfAbsent(requester, owner) != null) {
            sendEntityResult(player, op, "chunk_leap.validate.preparing");
            return;
        }
        try {
            runAfterPreload(player, ChunkTicketLeaseManager.acquireAndLoad(level, owner, region)
                    .orTimeout(25, TimeUnit.SECONDS), () -> {
                if (!owner.equals(ENTITY_PRELOADS.get(requester))) return;
                try {
                    commitStructureTeleport(player, packet, level, target, structureRotation);
                } catch (RuntimeException failure) {
                    AcademyCraft.LOGGER.error("Chunk leap structure operation {} failed", op, failure);
                    sendEntityResult(player, op, "chunk_leap.reason.structure_unsafe");
                } finally {
                    releaseEntityPreload(requester, owner);
                }
            }, () -> {
                if (releaseEntityPreload(requester, owner))
                    sendEntityResult(player, op, "chunk_leap.reason.load_failed");
            });
        } catch (RuntimeException failure) {
            releaseEntityPreload(requester, owner);
            AcademyCraft.LOGGER.error("Chunk leap structure preload {} failed", op, failure);
            sendEntityResult(player, op, "chunk_leap.reason.load_failed");
        }
    }

    private static void onOrdinaryEntityTeleport(ServerPlayer player, ChunkLeap skill, MinecraftServer server,
                                                 ChunkLeapPackets.EntityTeleportPacket packet) {
        var op = packet.opId();
        var uuid = packet.entityUuid();
        var sourceName = packet.sourceDimensionId();
        if (op == null || uuid == null || sourceName == null) {
            sendEntityResult(player, op, "chunk_leap.reason.entity_missing");
            return;
        }
        var sourceId = ResourceLocation.tryParse(sourceName);
        var targetId = ResourceLocation.tryParse(packet.dimensionId());
        var source = sourceId == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, sourceId));
        var target = targetId == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, targetId));
        if (source == null || target == null) {
            sendEntityResult(player, op, "chunk_leap.reason.dimension_missing");
            return;
        }
        var column = new BlockPos(packet.targetX(), target.getMinBuildHeight(), packet.targetZ());
        var subject = source.getEntity(uuid);
        var reason = entityAdmission(player, skill, source, target, sourceName, uuid, subject, column);
        if (reason != null) {
            sendEntityResult(player, op, reason);
            return;
        }
        var requester = player.getUUID();
        var owner = ChunkTicketLeaseManager.preloadOwner(requester) + ":entity:" + op;
        if (ENTITY_PRELOADS.putIfAbsent(requester, owner) != null) {
            sendEntityResult(player, op, "chunk_leap.validate.preparing");
            return;
        }
        var region = ChunkLeapRegion.ofChunks(target.dimension(), (column.getX() >> 4) - 1, (column.getZ() >> 4) - 1, 3, 3);
        try {
            runAfterPreload(player, ChunkTicketLeaseManager.acquireAndLoad(target, owner, region)
                    .orTimeout(25, TimeUnit.SECONDS), () -> {
                if (!owner.equals(ENTITY_PRELOADS.get(requester))) return;
                try {
                    if (player.isRemoved() || player.hasDisconnected()) return;
                    var denied = entityAdmission(player, skill, source, target, sourceName, uuid, subject, column);
                    if (denied != null) {
                        sendEntityResult(player, op, denied);
                        return;
                    }
                    var safe = TeleportSafety.findSafe(subject, target, landingPosition(target, column));
                    if (safe == null || EntityMotionGuard.shouldBlockTeleport(subject, safe)) {
                        sendEntityResult(player, op, "chunk_leap.reason.blocked");
                        return;
                    }
                    var charged = skill.executeEntityTeleport(player, () -> {
                        var arrived = ChunkLeapTravel.move(subject, target, safe, false);
                        if (arrived != null) {
                            SkillSounds.CHUNK_LEAP_UNIT.play(arrived);
                            arrived.resetFallDistance();
                            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 9);
                        }
                        sendEntityResult(player, op, arrived == null ? "chunk_leap.reason.blocked" : "");
                    });
                    if (!charged) sendEntityResult(player, op, "chunk_leap.reason.cost");
                } catch (RuntimeException failure) {
                    AcademyCraft.LOGGER.error("Chunk leap entity operation {} failed", op, failure);
                    sendEntityResult(player, op, "chunk_leap.reason.blocked");
                } finally {
                    releaseEntityPreload(requester, owner);
                }
            }, () -> {
                if (releaseEntityPreload(requester, owner))
                    sendEntityResult(player, op, "chunk_leap.reason.load_failed");
            });
        } catch (RuntimeException failure) {
            releaseEntityPreload(requester, owner);
            AcademyCraft.LOGGER.error("Chunk leap entity preload {} failed", op, failure);
            sendEntityResult(player, op, "chunk_leap.reason.load_failed");
        }
    }

    private static @Nullable String entityAdmission(ServerPlayer player, ChunkLeap skill, ServerLevel source,
                                                    ServerLevel target, String sourceName, UUID uuid, @Nullable Entity subject, BlockPos column) {
        if (!skill.isEnabled(player)) return "chunk_leap.reason.cost";
        if (subject == null || !subject.isAlive() || subject.isRemoved() || subject.level() != source
                || source.getEntity(uuid) != subject || !ChunkMapViewService.wasEntityAdvertised(player, sourceName, uuid)) {
            return "chunk_leap.reason.entity_missing";
        }
        if (!target.getWorldBorder().isWithinBounds(column)
                || !Level.isInSpawnableBounds(column)
                || SpatialTransferProtection.isTeleportBlocked(player, subject)
                || (subject.isPassenger() || subject.isVehicle())) {
            return "chunk_leap.reason.blocked";
        }
        return null;
    }

    private static void sendEntityResult(ServerPlayer player, @Nullable UUID op, String reason) {
        if (!player.isRemoved() && !player.hasDisconnected()) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.TeleportResultPacket(op, reason.isEmpty(), reason));
        }
    }

    private static boolean releaseEntityPreload(UUID requester, String owner) {
        if (!ENTITY_PRELOADS.remove(requester, owner)) return false;
        ChunkTicketLeaseManager.release(owner);
        return true;
    }

    @SubscribeEvent
    public static void onEntityTeleportLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        var uuid = event.getEntity().getUUID();
        var owner = ENTITY_PRELOADS.get(uuid);
        if (owner != null) releaseEntityPreload(uuid, owner);
    }

    @SubscribeEvent
    public static void onEntityTeleportStop(ServerStoppingEvent ignored) {
        ENTITY_PRELOADS.forEach(ChunkSwapService::releaseEntityPreload);
    }

    private static void commitStructureTeleport(ServerPlayer player, ChunkLeapPackets.EntityTeleportPacket packet,
                                                ServerLevel level, BlockPos target, @Nullable StructurePose structureRotation) {
        if (player.isRemoved() || player.hasDisconnected()) return;
        if (packet.structure() != null) {
            var advertised = ChunkMapViewService.advertisedStructure(player, packet.structure());
            var access = StructureBackendRouter.orientationAccess(player.serverLevel(), packet.structure().reference()).orElse(null);
            var body = access == null ? null : access.observe(player.serverLevel(), packet.structure().reference()).orElse(null);
            boolean ok = false;
            if (advertised && level == player.serverLevel() && body != null && body.runtimeId().equals(packet.structure().runtimeId())) {
                var rotation = structureRotation == null ? body.motion().pose() : structureRotation;
                var centered = StructureTeleportMath.destination(body.motion().pose(), body.motion().localCenterOfMass(), Vec3.ZERO, rotation);
                double minimum = body.localBoxes().stream().mapToDouble(box -> TranslationSweep.Box.of(box, centered).bounds().minY).min().orElse(0);
                var landing = landingPosition(level, target);
                ok = teleportStructure(player, packet.structure(), landing.add(0, -minimum + .01, 0), structureRotation);
            }
            sendEntityResult(player, packet.opId(), ok ? "" :
                    advertised ? "chunk_leap.reason.structure_unsafe" : "chunk_leap.reason.structure_stale");
        }
    }

    public static boolean teleportStructure(ServerPlayer player, ProgramStructureReference target,
                                            Vec3 destinationCenter, boolean alignDirection) {
        return teleportStructure(player, target, destinationCenter,
                alignDirection ? TeleportStructures.facing(player.getYRot(), player.getXRot()) : null);
    }

    private static boolean teleportStructure(ServerPlayer player, ProgramStructureReference target,
                                             Vec3 destinationCenter, @Nullable StructurePose rotation) {
        if (!target.reference().dimension().equals(player.serverLevel().dimension().location())) return false;
        var request = new StructureTeleports.Request(target.reference(), target.runtimeId(), destinationCenter,
                rotation);
        if (StructureTeleports.check(player.serverLevel(), player, request) != StructureTeleports.Result.READY) return false;
        var moved = new boolean[1];
        Skills.CHUNK_LEAP.get().executeEntityTeleport(player, () -> moved[0] =
                StructureTeleports.teleport(player.serverLevel(), player, request) == StructureTeleports.Result.TELEPORTED);
        if (moved[0]) SkillSounds.CHUNK_LEAP_UNIT.play(player);
        if (moved[0]) AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 9);
        return moved[0];
    }

    public static void onPlayerTeleport(@Nullable ServerPlayer player, ChunkLeapPackets.@Nullable PlayerTeleportPacket packet) {
        if (player == null || packet == null) return;
        var skill = Skills.CHUNK_LEAP.get();
        var server = ServerHost.server(player.serverLevel());
        if (server == null) return;
        var id = ResourceLocation.tryParse(packet.dimensionId());
        var level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.TeleportResultPacket(
                    false, "chunk_leap.reason.dimension_missing"));
            return;
        }
        var chunkX = packet.blockX() >> 4;
        var chunkZ = packet.blockZ() >> 4;
        var owner = ChunkTicketLeaseManager.preloadOwner(player.getUUID()) + ":tp:" + UUID.randomUUID();

        var region = ChunkLeapRegion.ofChunks(level.dimension(), chunkX - 1, chunkZ - 1, 3, 3);
        runAfterPreload(player, ChunkTicketLeaseManager.acquireAndLoad(level, owner, region), () -> {
            try {
                if (player.isRemoved() || player.hasDisconnected()) return;
                commitPlayerTeleport(player, skill, level, packet.blockX(), packet.blockZ());
            } finally {
                ChunkTicketLeaseManager.release(owner);
            }
        }, () -> reportPreloadFailure(player));
    }

    private static void commitPlayerTeleport(ServerPlayer player, ChunkLeap skill, ServerLevel level,
                                             int blockX, int blockZ) {
        var surface = MapTileBuilder.visibleSurfaceY(level, blockX, blockZ);
        var y = surface >= level.getMinBuildHeight() ? surface + 1 : level.getMinBuildHeight();
        var desired = new Vec3(blockX + 0.5, y, blockZ + 0.5);
        var safe = TeleportSafety.findSafe(player, level, desired);
        if (safe == null) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.TeleportResultPacket(
                    false, "chunk_leap.reason.blocked"));
            return;
        }
        var charged = skill.executeEntityTeleport(player, () -> {
            var ok = ChunkLeapTravel.move(player, level, safe, true) != null;
            if (ok) {
                SkillSounds.CHUNK_LEAP_UNIT.play(player);
                player.resetFallDistance();
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 9);
            }
            MisakaNetworkServer.send(player, new ChunkLeapPackets.TeleportResultPacket(
                    ok, ok ? "" : "chunk_leap.reason.blocked"));
        });
        if (!charged) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.TeleportResultPacket(
                    false, "chunk_leap.reason.cost"));
        }
    }

    public static void onInspectRequest(@Nullable ServerPlayer player, ChunkLeapPackets.@Nullable InspectRequestPacket packet) {
        if (player == null || packet == null) return;
        var server = ServerHost.server(player.serverLevel());
        if (server == null) return;
        var id = ResourceLocation.tryParse(packet.dimensionId());
        var level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) return;

        var chunkX = packet.chunkX();
        var chunkZ = packet.chunkZ();

        if (level.getChunkSource().getChunkNow(chunkX, chunkZ) != null) {
            MisakaNetworkServer.send(player, ChunkLeapPackets.InspectResultPacket.from(packet.epoch(),
                    ChunkLeapInspector.inspect(level, chunkX, chunkZ)));
            return;
        }
        var owner = ChunkTicketLeaseManager.preloadOwner(player.getUUID());
        var region = ChunkLeapRegion.ofChunks(level.dimension(), chunkX, chunkZ, 1, 1);
        runAfterPreload(player, ChunkTicketLeaseManager.acquireAndLoad(level, owner, region), () -> {
            try {
                if (player.isRemoved() || player.hasDisconnected()) return;
                MisakaNetworkServer.send(player, ChunkLeapPackets.InspectResultPacket.from(packet.epoch(),
                        ChunkLeapInspector.inspect(level, chunkX, chunkZ)));
            } finally {
                ChunkTicketLeaseManager.release(owner);
            }
        }, () -> reportPreloadFailure(player));
    }

    private static Vec3 landingPosition(ServerLevel level, BlockPos target) {
        var surface = MapTileBuilder.visibleSurfaceY(level, target.getX(), target.getZ());
        var y = surface >= level.getMinBuildHeight() ? surface + 1 : target.getY();
        return new Vec3(target.getX() + 0.5, y, target.getZ() + 0.5);
    }

    private static int slotIndex(int chunkX, int chunkZ, int v) {
        return Math.floorMod(chunkZ, v) * v + Math.floorMod(chunkX, v);
    }

    private static int clientSlotCount(ServerPlayer player) {
        var server = ServerHost.server(player.serverLevel());
        var serverViewDistance = server == null ? 10 : server.getPlayerList().getViewDistance();
        var clientViewRange = Math.clamp(player.requestedViewDistance(), 2, Math.max(2, serverViewDistance));
        return Math.max(2, clientViewRange) + 3;
    }

    private static int godViewChunkRadius(ServerPlayer player) {
        return Math.clamp(player.requestedViewDistance(), 2, 8);
    }

    public static void onGodViewRequest(@Nullable ServerPlayer player, ChunkLeapPackets.@Nullable GodViewRequestPacket packet) {
        if (player == null || packet == null) return;
        if (!packet.enter()) {
            endGodView(player, packet.dimensionId());
            return;
        }
        var server = ServerHost.server(player.serverLevel());
        if (server == null) return;
        var id = ResourceLocation.tryParse(packet.dimensionId());
        var level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) return;

        var sameDimension = level == player.serverLevel();
        var chunkX = packet.blockX() >> 4;
        var chunkZ = packet.blockZ() >> 4;

        var surfaceY = MapTileBuilder.visibleSurfaceY(level, packet.blockX(), packet.blockZ());

        if (!sameDimension) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.GodViewStatusPacket(
                    packet.dimensionId(), true, false, packet.blockX(), surfaceY, packet.blockZ()));
            return;
        }

        var generation = UUID.randomUUID();
        GOD_VIEW_GENERATIONS.put(player.getUUID(), generation);
        var existing = STREAMED.get(player.getUUID());
        var radius = godViewChunkRadius(player);

        if (existing != null && existing.dimension.equals(level.dimension()) && existing.covers(chunkX, chunkZ)) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.GodViewStatusPacket(
                    packet.dimensionId(), true, true, packet.blockX(), surfaceY, packet.blockZ()));
            return;
        }

        var owner = godViewOwner(player);
        var region = ChunkLeapRegion.ofChunks(level.dimension(),
                chunkX - radius, chunkZ - radius, radius * 2 + 1, radius * 2 + 1);
        runAfterPreload(player, ChunkTicketLeaseManager.acquireAndLoad(level, owner, region), () -> {
            var playerId = player.getUUID();
            var stillCurrent = generation.equals(GOD_VIEW_GENERATIONS.get(playerId));
            if (!stillCurrent || player.isRemoved() || player.hasDisconnected() || player.serverLevel() != level) {

                if (GOD_VIEW_GENERATIONS.remove(playerId, generation)) {
                    ChunkTicketLeaseManager.release(owner);
                }
                return;
            }
            streamGodView(player, level, chunkX, chunkZ, radius);
            MisakaNetworkServer.send(player, new ChunkLeapPackets.GodViewStatusPacket(
                    packet.dimensionId(), true, true, packet.blockX(), surfaceY, packet.blockZ()));
        }, () -> {
            if (GOD_VIEW_GENERATIONS.remove(player.getUUID(), generation)) reportPreloadFailure(player);
        });
    }

    private static void streamGodView(ServerPlayer player, ServerLevel level,
                                      int chunkX, int chunkZ, int radius) {
        var streamed = STREAMED.computeIfAbsent(player.getUUID(),
                ignored -> new StreamedView(level.dimension(), clientSlotCount(player)));
        streamed.record(chunkX, chunkZ, radius);
        player.connection.send(new ClientboundSetChunkCacheCenterPacket(chunkX, chunkZ));
        for (var dx = -radius; dx <= radius; dx++) {
            for (var dz = -radius; dz <= radius; dz++) {
                var chunk = level.getChunkSource().getChunkNow(chunkX + dx, chunkZ + dz);
                if (chunk != null) sendWholeChunk(player, level, chunk);
            }
        }
    }

    private static void endGodView(ServerPlayer player, String dimensionId) {
        var streamed = STREAMED.remove(player.getUUID());
        invalidateGodView(player);
        var centerX = player.chunkPosition().x;
        var centerZ = player.chunkPosition().z;

        player.connection.send(new ClientboundSetChunkCacheCenterPacket(centerX, centerZ));
        if (streamed != null) {
            restoreDisplacedChunks(player, streamed);
        }
        MisakaNetworkServer.send(player, new ChunkLeapPackets.GodViewStatusPacket(
                dimensionId, false, true, 0, 0, 0));
    }

    private static void restoreDisplacedChunks(ServerPlayer player, StreamedView streamed) {
        var level = player.serverLevel();
        if (!level.dimension().equals(streamed.dimension)) return;
        var v = streamed.cacheRadius * 2 + 1;
        var center = player.chunkPosition();
        var radius = streamed.cacheRadius;
        for (var dx = -radius; dx <= radius; dx++) {
            for (var dz = -radius; dz <= radius; dz++) {
                var x = center.x + dx;
                var z = center.z + dz;
                if (!streamed.writtenSlots.contains(slotIndex(x, z, v))) continue;
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk != null) sendWholeChunk(player, level, chunk);
            }
        }
    }

    private static void sendWholeChunk(ServerPlayer player, ServerLevel level, LevelChunk chunk) {
        player.connection.send(new ClientboundLevelChunkWithLightPacket(
                chunk, level.getLightEngine(), null, null));
    }

    public static void forgetStreamedView(@Nullable ServerPlayer player) {
        if (player == null) return;
        STREAMED.remove(player.getUUID());
        invalidateGodView(player);
    }

    private static String godViewOwner(ServerPlayer player) {
        return ChunkTicketLeaseManager.preloadOwner(player.getUUID()) + ":god";
    }

    private static void invalidateGodView(@Nullable ServerPlayer player) {
        if (player == null) return;
        GOD_VIEW_GENERATIONS.remove(player.getUUID());
        ChunkTicketLeaseManager.release(godViewOwner(player));
    }

    private static String structureRefusalReason(RuntimeException failure) {
        if (failure instanceof TeleportDevices.Refusal) return failure.getMessage();
        return failure instanceof ChunkStructureSwap.Refusal refusal ? refusal.translationKey() : "chunk_leap.reason.structure_unsafe";
    }

    private static void runAfterPreload(ServerPlayer player, CompletableFuture<?> loading,
                                        Runnable onLoaded, Runnable onFailure) {
        loading.whenCompleteAsync((ignored, failure) -> {
            if (failure == null) {
                onLoaded.run();
            } else {
                AcademyCraft.LOGGER.error("Chunk leap preload failed for player {}", player.getUUID(), failure);
                onFailure.run();
            }
        }, player.serverLevel().getServer()).exceptionally(failure -> {
            AcademyCraft.LOGGER.error("Chunk leap operation failed after preload for player {}",
                    player.getUUID(), failure);
            return null;
        });
    }

    private static void reportPreloadFailure(ServerPlayer player) {
        if (!player.isRemoved() && !player.hasDisconnected()) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.TeleportResultPacket(
                    false, "chunk_leap.reason.load_failed"));
        }
    }

    private static void sendPreload(ServerPlayer player, UUID opId, ChunkLeapRegion region,
                                    int loaded, int total, boolean ready) {
        MisakaNetworkServer.send(player, new ChunkLeapPackets.PreloadStatusPacket(
                opId, region.dimension().location().toString(), ready, loaded, total));
    }

    private static void releasePreloadLeases(ServerPlayer player) {
        var base = ChunkTicketLeaseManager.preloadOwner(player.getUUID());
        ChunkTicketLeaseManager.release(base + ":a");
        ChunkTicketLeaseManager.release(base + ":b");
        ChunkTicketLeaseManager.release(base);
    }

    private static int countEntities(ServerLevel level, ChunkLeapSelection selection) {
        var count = 0;
        for (var chunk : selection.chunks()) {
            var aabb = new AABB(chunk.getMinBlockX(), level.getMinBuildHeight(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX() + 1.0, (level.getMaxBuildHeight() - 1), chunk.getMaxBlockZ() + 1.0);
            count += level.getEntitiesOfClass(Entity.class, aabb,
                    candidate -> !(candidate instanceof ServerPlayer)).size();
        }
        return count;
    }

    static @Nullable String validateSelections(@Nullable ChunkLeapSelection source, @Nullable ChunkLeapSelection target) {
        if (source == null || target == null) return "chunk_leap.reason.invalid_region";
        if (source.isEmpty() || target.isEmpty()) return "chunk_leap.reason.invalid_region";
        if (source.count() > MAX_SWAP_CHUNKS) return "chunk_leap.reason.too_large";

        var occupied = new HashSet<>(source.chunks());
        if (occupied.size() != source.count()) return "chunk_leap.reason.invalid_region";
        if (source.dimension().equals(target.dimension()) && target.chunks().stream().anyMatch(occupied::contains)) {
            return "chunk_leap.reason.overlap";
        }
        return null;
    }

    static @Nullable String validate(ChunkLeapSelection source, ChunkLeapSelection target,
                                     MinecraftServer server) {
        var reason = validateSelections(source, target);
        if (reason != null) return reason;
        var levelA = server.getLevel(source.dimension());
        var levelB = server.getLevel(target.dimension());
        if (levelA == null || levelB == null) return "chunk_leap.reason.dimension_missing";
        if (levelA == levelB) return null;

        if (ChunkVerticalBand.overlap(levelA, levelB).isEmpty()) {
            return "chunk_leap.reason.no_vertical_overlap";
        }
        return null;
    }

    private static final class ActiveSwap {
        private final ServerPlayer player;
        private final UUID opId;
        private final ServerLevel levelA;
        private final ServerLevel levelB;
        private final ChunkLeapSelection source;
        private final ChunkLeapSelection target;
        private final boolean movePlayers;
        private final List<List<Integer>> batches;
        private final List<ServerPlayer> carriedPlayers = new ArrayList<>();
        private final List<CompletableFuture<Void>> lightingTasks = new ArrayList<>();
        private int cursor;
        private @Nullable CompletableFuture<Void> lightingCompletion;
        private boolean structureFailure;
        private String structureFailureReason = "chunk_leap.reason.structure_unsafe";

        private ActiveSwap(ServerPlayer player, UUID opId, ServerLevel levelA, ServerLevel levelB,
                           ChunkLeapSelection source, ChunkLeapSelection target, List<List<Integer>> batches,
                           boolean movePlayers) {
            this.player = player;
            this.opId = opId;
            this.levelA = levelA;
            this.levelB = levelB;
            this.source = source;
            this.target = target;
            this.batches = batches;
            this.movePlayers = movePlayers;
        }
    }

    private record CarrierResync(ServerPlayer player, ResourceKey<Level> dimension,
                                 boolean resetCacheCenter, long dueTick) {
    }

    private static final class StreamedView {
        private final ResourceKey<Level> dimension;
        private final int cacheRadius;
        private final Set<Integer> writtenSlots = new HashSet<>();
        private int minChunkX;
        private int minChunkZ;
        private int side;

        private StreamedView(ResourceKey<Level> dimension, int cacheRadius) {
            this.dimension = dimension;
            this.cacheRadius = cacheRadius;
        }

        private void record(int chunkX, int chunkZ, int radius) {
            this.minChunkX = chunkX - radius;
            this.minChunkZ = chunkZ - radius;
            this.side = radius * 2 + 1;
            var v = cacheRadius * 2 + 1;
            for (var dx = 0; dx < side; dx++) {
                for (var dz = 0; dz < side; dz++) {
                    writtenSlots.add(slotIndex(minChunkX + dx, minChunkZ + dz, v));
                }
            }
        }

        private boolean covers(int chunkX, int chunkZ) {
            return side > 0 && chunkX >= minChunkX && chunkZ >= minChunkZ
                    && chunkX < minChunkX + side && chunkZ < minChunkZ + side;
        }
    }
}
