package org.academy.internal.common.ability.teleport.map;

import net.minecraft.Util;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.structure.StructureRef;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.academy.internal.common.ability.teleport.chunk.ChunkSwapService;
import org.academy.internal.common.ability.teleport.chunk.ChunkTicketLeaseManager;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.util.ServerHost;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import java.util.*;

@EventBusSubscriber
public final class ChunkMapViewService {

    private static final int TILE_BUDGET_PER_TICK = 48;

    private static final long TILE_TIME_BUDGET_MS = 4L;

    private static final int ENTITY_INTERVAL_TICKS = 10;

    private static final int MIN_ENTITY_INTERVAL_TICKS = 5;
    private static final int MAX_ENTITY_INTERVAL_TICKS = 40;

    private static final int ENTITY_ADVERTISEMENT_TTL_TICKS = 600;
    private static final int MAX_ENTITY_ADVERTISEMENTS = 4 * ChunkLeapPackets.EntitiesPacket.MAX_MARKERS;

    private static final int MIN_LOAD_SIDE = 16;

    private static final int RETRY_BUDGET_PER_TICK = 64;

    private static final int MAX_RETRY_TICKS = 200;

    private static final Map<UUID, ViewSession> SESSIONS = new HashMap<>();

    private static final Map<UUID, LinkedHashMap<EntityAdvertisement, Long>> ADVERTISED_ENTITIES = new HashMap<>();

    private ChunkMapViewService() {
    }

    public static void onViewRequest(@Nullable ServerPlayer player, ChunkLeapPackets.@Nullable ViewRequestPacket packet) {
        if (player == null || packet == null || packet.region() == null) return;
        var server = ServerHost.server(player.serverLevel());
        if (server == null) return;
        var region = boundByViewDistance(player, packet.region());
        var level = server.getLevel(region.dimension());
        if (level == null) return;

        var session = SESSIONS.computeIfAbsent(player.getUUID(), ViewSession::new);

        if (packet.entityRefreshTicks() > 0) {
            session.entityIntervalTicks = Math.clamp(packet.entityRefreshTicks(),
                    MIN_ENTITY_INTERVAL_TICKS, MAX_ENTITY_INTERVAL_TICKS);
        }
        var newPage = !region.dimension().equals(session.dimension) || packet.epoch() != session.epoch;
        if (newPage) {
            session.structureMarkerIds.clear();
            session.advertisedStructures.clear();
            if (session.dimension != null) {

                ChunkTicketLeaseManager.cancelViewLease(
                        ChunkTicketLeaseManager.viewOwner(player.getUUID(), session.dimension));
            }
            session.dimension = region.dimension();
            session.epoch = packet.epoch();
            session.pending.clear();
            session.awaiting.clear();
            queueAll(session, region);
            session.lastEntityTick = 0;
        } else {
            queueMissing(session, region);
        }
        session.region = region;
        session.lastStatusTick = 0;
        ChunkTicketLeaseManager.requestViewLease(level,
                ChunkTicketLeaseManager.viewOwner(player.getUUID(), region.dimension()), region);
    }

    static ChunkLeapRegion boundByViewDistance(ServerPlayer player, ChunkLeapRegion requested) {
        return boundByViewDistance(Math.max(2, player.requestedViewDistance()), requested);
    }

    static ChunkLeapRegion boundByViewDistance(int requestedDistance, ChunkLeapRegion requested) {
        var maxSide = Math.clamp(requestedDistance, MIN_LOAD_SIDE, ChunkLeapRegion.MAX_SIDE);
        if (requested.width() <= maxSide && requested.height() <= maxSide) return requested;
        var width = Math.min(requested.width(), maxSide);
        var height = Math.min(requested.height(), maxSide);
        return ChunkLeapRegion.ofChunks(requested.dimension(),
                requested.minChunkX() + (requested.width() - width) / 2,
                requested.minChunkZ() + (requested.height() - height) / 2,
                width, height);
    }

    public static void onViewRelease(@Nullable ServerPlayer player, ChunkLeapPackets.ViewReleasePacket packet) {
        if (player == null) return;
        var session = SESSIONS.remove(player.getUUID());
        if (session != null) {
            releaseSession(session);
            return;
        }

        var id = ResourceLocation.tryParse(packet.dimensionId());
        if (id != null) {
            ChunkTicketLeaseManager.cancelViewLease(ChunkTicketLeaseManager.viewOwner(player.getUUID(),
                    ResourceKey.create(Registries.DIMENSION, id)));
        }
    }

    private static void queueAll(ViewSession session, ChunkLeapRegion region) {
        for (var x = region.minChunkX(); x <= region.maxChunkX(); x++) {
            for (var z = region.minChunkZ(); z <= region.maxChunkZ(); z++) {
                session.pending.add(new ChunkPos(x, z));
            }
        }
    }

    private static void queueMissing(ViewSession session, ChunkLeapRegion region) {
        var inView = new HashSet<ChunkPos>();
        for (var x = region.minChunkX(); x <= region.maxChunkX(); x++) {
            for (var z = region.minChunkZ(); z <= region.maxChunkZ(); z++) {
                inView.add(new ChunkPos(x, z));
            }
        }
        session.pending.retainAll(inView);
        session.awaiting.keySet().retainAll(inView);
        var queued = new HashSet<>(session.pending);
        for (var pos : inView) {
            if (queued.add(pos)) session.pending.add(pos);
        }
    }

    public static void invalidateChunks(@Nullable ServerLevel level, @Nullable ChunkLeapRegion changed) {
        if (level == null || changed == null) return;
        var dimensionId = level.dimension().location().toString();
        for (var session : SESSIONS.values()) {
            if (session.dimension == null || session.region == null) continue;
            if (!session.dimension.location().toString().equals(dimensionId)) continue;
            var overlap = intersect(session.region, changed);
            if (overlap == null) continue;
            for (var x = overlap.minChunkX(); x <= overlap.maxChunkX(); x++) {
                for (var z = overlap.minChunkZ(); z <= overlap.maxChunkZ(); z++) {
                    var pos = new ChunkPos(x, z);
                    session.awaiting.remove(pos);
                    if (!session.pending.contains(pos)) session.pending.add(pos);
                }
            }
        }
    }

    private static @Nullable ChunkLeapRegion intersect(ChunkLeapRegion a, ChunkLeapRegion b) {
        if (!a.dimension().equals(b.dimension())) return null;
        var minX = Math.max(a.minChunkX(), b.minChunkX());
        var minZ = Math.max(a.minChunkZ(), b.minChunkZ());
        var maxX = Math.min(a.maxChunkX(), b.maxChunkX());
        var maxZ = Math.min(a.maxChunkZ(), b.maxChunkZ());
        if (maxX < minX || maxZ < minZ) return null;
        return ChunkLeapRegion.ofChunks(a.dimension(), minX, minZ, maxX - minX + 1, maxZ - minZ + 1);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var tick = server.getTickCount();
        ADVERTISED_ENTITIES.entrySet().removeIf(entry -> {
            if (server.getPlayerList().getPlayer(entry.getKey()) == null) return true;
            var advertisements = entry.getValue();
            while (!advertisements.isEmpty()
                    && tick - advertisements.firstEntry().getValue() >= ENTITY_ADVERTISEMENT_TTL_TICKS) {
                advertisements.pollFirstEntry();
            }
            return advertisements.isEmpty();
        });
        if (SESSIONS.isEmpty()) return;
        var snapshot = List.copyOf(SESSIONS.entrySet());
        for (var entry : snapshot) {
            var player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                if (SESSIONS.remove(entry.getKey()) != null) releaseSession(entry.getValue());
                continue;
            }
            var session = entry.getValue();
            if (session.dimension == null || session.region == null) continue;
            var level = server.getLevel(session.dimension);
            if (level == null) continue;
            retryAwaiting(session, level, tick);
            rasterise(player, session, level, session.dimension, tick);
            maybeSendEntities(player, session, level, tick);
        }
    }

    private static void retryAwaiting(ViewSession session, ServerLevel level, long tick) {
        if (session.awaiting.isEmpty()) return;
        var checked = 0;
        var iterator = session.awaiting.entrySet().iterator();
        while (iterator.hasNext() && checked < RETRY_BUDGET_PER_TICK) {
            var entry = iterator.next();
            checked++;
            var pos = entry.getKey();
            if (level.hasChunk(pos.x, pos.z)) {
                iterator.remove();
                session.pending.add(pos);
            } else if (tick - entry.getValue() > MAX_RETRY_TICKS) {
                iterator.remove();
            }
        }
    }

    private static void rasterise(ServerPlayer player, ViewSession session, ServerLevel level,
                                  ResourceKey<Level> dimension, long tick) {
        if (session.pending.isEmpty()) {

            if (session.awaiting.isEmpty() && tick - session.lastStatusTick >= 10) {
                session.lastStatusTick = tick;
                sendViewStatus(player, session, level, dimension);
            }
            return;
        }
        var deadline = Util.getMillis() + TILE_TIME_BUDGET_MS;
        var texels = new int[MapTileBuilder.texelCount()];
        var tiles = new ArrayList<ChunkLeapPackets.Tile>();
        var attempts = 0;
        while (tiles.size() < TILE_BUDGET_PER_TICK
                && tiles.size() < ChunkLeapPackets.TilesPacket.MAX_TILES
                && !session.pending.isEmpty()
                && attempts < RETRY_BUDGET_PER_TICK) {
            var pos = session.pending.poll();
            attempts++;
            if (MapTileBuilder.sampleChunk(level, pos.x, pos.z, texels)) {
                tiles.add(new ChunkLeapPackets.Tile(pos.x, pos.z, texels.clone()));
            } else {

                session.awaiting.putIfAbsent(pos, tick);
            }
            if (Util.getMillis() >= deadline) break;
        }
        if (!tiles.isEmpty()) {
            MisakaNetworkServer.send(player, new ChunkLeapPackets.TilesPacket(
                    dimension.location().toString(), session.epoch, tiles));
        }
    }

    private static void maybeSendEntities(ServerPlayer player, ViewSession session, ServerLevel level, long tick) {
        if (session.region == null || tick - session.lastEntityTick < session.entityIntervalTicks) return;
        session.lastEntityTick = tick;

        var region = session.region;
        var aabb = new AABB(region.minBlockX(), level.getMinBuildHeight(), region.minBlockZ(),
                region.maxBlockX() + 1.0, (level.getMaxBuildHeight() - 1), region.maxBlockZ() + 1.0);
        var markers = new ArrayList<ChunkLeapPackets.Marker>();
        for (var entity : level.getEntitiesOfClass(Entity.class, aabb, candidate -> !candidate.isRemoved())) {
            if (markers.size() >= ChunkLeapPackets.EntitiesPacket.MAX_MARKERS) break;
            var category = categoryOf(entity);
            if (category < 0) continue;
            var pos = entity.blockPosition();
            var entityUuid = entity.getUUID();
            var playerId = entity instanceof Player ? entityUuid : null;
            markers.add(new ChunkLeapPackets.Marker(entity.getId(), category,
                    BuiltInRegistries.ENTITY_TYPE.getId(entity.getType()), pos.getX(), pos.getZ(), playerId, null,
                    entityUuid));
        }
        session.advertisedStructures.clear();
        var markerIds = new HashSet<>(markers.stream().map(ChunkLeapPackets.Marker::entityId).toList());
        try {
            for (var access : StructureBackendRouter.orientationBackends(level)) {
                var nearby = access.nearby(level, aabb, 256);
                for (var body : nearby.bodies()) {
                    if (markers.size() >= ChunkLeapPackets.EntitiesPacket.MAX_MARKERS) break;
                    var center = body.motion().pose().localToWorldPoint(body.motion().localCenterOfMass());
                    if (!aabb.contains(center)) continue;
                    var markerId = session.structureMarkerIds.get(body.reference());
                    if (markerId == null || markerIds.contains(markerId)) {
                        while (markerIds.contains(session.nextStructureMarker)) session.nextStructureMarker--;
                        markerId = session.nextStructureMarker--;
                        session.structureMarkerIds.put(body.reference(), markerId);
                    }
                    markerIds.add(markerId);
                    session.advertisedStructures.put(body.reference(), body.runtimeId());
                    markers.add(new ChunkLeapPackets.Marker(markerId, ChunkLeapPackets.CAT_OTHER, -1,
                            (int) Math.floor(center.x), (int) Math.floor(center.z), null,
                            new ProgramStructureReference(body.reference(), body.runtimeId())));
                }
            }
        } catch (IllegalStateException unavailable) {
            session.advertisedStructures.clear();
        }
        session.structureMarkerIds.keySet().retainAll(session.advertisedStructures.keySet());
        var dimensionId = level.dimension().location().toString();
        MisakaNetworkServer.send(player, new ChunkLeapPackets.EntitiesPacket(dimensionId, session.epoch, markers));
        rememberEntityAdvertisements(player.getUUID(), dimensionId, markers, tick);
    }

    private static void rememberEntityAdvertisements(UUID requester, String dimensionId,
                                                     List<ChunkLeapPackets.Marker> markers, long tick) {
        var advertisements = ADVERTISED_ENTITIES.get(requester);
        for (var marker : markers) {
            var entityUuid = marker.entityUuid();
            if (entityUuid == null) continue;
            if (advertisements == null) {
                advertisements = new LinkedHashMap<>();
                ADVERTISED_ENTITIES.put(requester, advertisements);
            }

            advertisements.putLast(new EntityAdvertisement(dimensionId, entityUuid), tick);
            if (advertisements.size() > MAX_ENTITY_ADVERTISEMENTS) advertisements.pollFirstEntry();
        }
    }

    public static boolean wasEntityAdvertised(ServerPlayer player, String dimensionId, UUID entityUuid) {
        var advertisements = ADVERTISED_ENTITIES.get(player.getUUID());
        if (advertisements == null) return false;
        var advertisedAt = advertisements.get(new EntityAdvertisement(dimensionId, entityUuid));
        var server = ServerHost.server(player.serverLevel());
        return advertisedAt != null && server != null
                && server.getTickCount() - advertisedAt < ENTITY_ADVERTISEMENT_TTL_TICKS;
    }

    public static boolean advertisedStructure(ServerPlayer player,
                                              ProgramStructureReference target) {
        var session = SESSIONS.get(player.getUUID());
        return session != null && session.dimension != null
                && session.dimension.location().equals(target.reference().dimension())
                && target.runtimeId().equals(session.advertisedStructures.get(target.reference()));
    }

    static byte categoryOf(Entity entity) {
        if (entity instanceof Player) return ChunkLeapPackets.CAT_PLAYER;
        if (entity instanceof ItemEntity) return ChunkLeapPackets.CAT_ITEM;
        if (entity instanceof Projectile) return ChunkLeapPackets.CAT_PROJECTILE;
        if (entity instanceof LivingEntity living) {
            var category = living.getType().getCategory();
            if (category == MobCategory.MONSTER) return ChunkLeapPackets.CAT_HOSTILE;
            if (category == MobCategory.CREATURE || category == MobCategory.AMBIENT
                    || category == MobCategory.WATER_CREATURE || category == MobCategory.AXOLOTLS) {
                return ChunkLeapPackets.CAT_PASSIVE;
            }
            return ChunkLeapPackets.CAT_NEUTRAL;
        }
        return -1;
    }

    private static void sendViewStatus(ServerPlayer player, ViewSession session, ServerLevel level,
                                       ResourceKey<Level> dimension) {
        var region = session.region;
        if (region == null) return;
        var total = 0;
        var loaded = 0;
        for (var x = region.minChunkX(); x <= region.maxChunkX(); x++) {
            for (var z = region.minChunkZ(); z <= region.maxChunkZ(); z++) {
                total++;
                if (level.hasChunk(x, z)) loaded++;
            }
        }
        MisakaNetworkServer.send(player, new ChunkLeapPackets.ViewStatusPacket(
                dimension.location().toString(), session.epoch, loaded, total));
    }

    private static void releaseSession(ViewSession session) {
        if (session.dimension != null) {
            ChunkTicketLeaseManager.cancelViewLease(
                    ChunkTicketLeaseManager.viewOwner(session.player, session.dimension));
        }
        ChunkTicketLeaseManager.release(ChunkTicketLeaseManager.preloadOwner(session.player));
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ADVERTISED_ENTITIES.remove(player.getUUID());
        var session = SESSIONS.remove(player.getUUID());
        if (session != null) releaseSession(session);
        ChunkSwapService.forgetStreamedView(player);
        ChunkTicketLeaseManager.release(ChunkTicketLeaseManager.preloadOwner(player.getUUID()));
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent ignored) {
        SESSIONS.clear();
        ADVERTISED_ENTITIES.clear();
        ChunkTicketLeaseManager.releaseAll();
    }

    public static void releasePlayer(ServerPlayer player) {
        var session = SESSIONS.remove(player.getUUID());
        if (session != null) releaseSession(session);
        ChunkTicketLeaseManager.release(ChunkTicketLeaseManager.preloadOwner(player.getUUID()));
    }

    private record EntityAdvertisement(String dimensionId, UUID entityUuid) {
    }

    private static final class ViewSession {
        private final UUID player;
        private final ArrayDeque<ChunkPos> pending = new ArrayDeque<>();
        private final Map<ChunkPos, Long> awaiting = new HashMap<>();
        private final Map<StructureRef, Integer> structureMarkerIds = new HashMap<>();
        private final Map<StructureRef, UUID> advertisedStructures = new HashMap<>();
        private @Nullable ResourceKey<Level> dimension;
        private @Nullable ChunkLeapRegion region;
        private int epoch;
        private int entityIntervalTicks = ENTITY_INTERVAL_TICKS;
        private long lastEntityTick;
        private long lastStatusTick;
        private int nextStructureMarker = Integer.MAX_VALUE;

        private ViewSession(UUID player) {
            this.player = player;
        }
    }
}
