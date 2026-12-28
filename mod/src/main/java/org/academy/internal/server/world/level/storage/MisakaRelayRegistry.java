package org.academy.internal.server.world.level.storage;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.academy.api.common.data.SavedDataType;
import org.academy.AcademyCraft;
import org.academy.internal.server.misaka.MisakaComputeIndex;
import org.academy.internal.server.misaka.MisakaOrbitalStrikeSupport;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class MisakaRelayRegistry {

    public static final int FORCE_CRASH_COUNTDOWN_TICKS = 20 * 60;

    public static final int CURRENT_DATA_VERSION = 1;

    public static final Codec<MisakaRelayRegistry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("data_version", 0).forGetter(r -> r.dataVersion),
            Codec.list(MisakaRelayEntry.ENTRY_CODEC).fieldOf("satellites").forGetter(MisakaRelayRegistry::snapshotList)
    ).apply(instance, MisakaRelayRegistry::fromCodec));

    int dataVersion = CURRENT_DATA_VERSION;
    final Map<UUID, MisakaRelayEntry> byId = new HashMap<>();
    final Map<Long, UUID> laserOwner = new HashMap<>();
    final Map<Long, Integer> poweredCountByNetDim = new HashMap<>();
    final Set<UUID> fedThisTick = new HashSet<>();

    final Set<UUID> recoveryFedThisTick = new HashSet<>();
    int respawnCheckTick;
    final MisakaRelayLifecycle lifecycle = new MisakaRelayLifecycle(this);
    final MisakaRelayPowerTicker power = new MisakaRelayPowerTicker(this);
    private Runnable persistentDirty = () -> {};
    private @Nullable transient MinecraftServer owningServer;
    private boolean legacyNetworkMigrated = true;

    public MisakaRelayRegistry() {
    }

    private void bindPersistentDirty(Runnable callback) {
        persistentDirty = callback;
    }

    void markPersistentDirty() {
        persistentDirty.run();
    }

    void markComputeDirty(@Nullable MinecraftServer server) {
        var override = MisakaComputeIndex.TESTING_OVERRIDE.get();
        if (override != null) {
            override.markDirty();
            return;
        }
        var resolved = server != null ? server : owningServer;
        if (resolved != null) {
            MisakaComputeIndex.get(resolved).markDirty();
        }
    }

    private static MisakaRelayRegistry fromCodec(int dataVersion, List<MisakaRelayEntry> entries) {
        var registry = new MisakaRelayRegistry();
        registry.dataVersion = dataVersion;
        for (var entry : entries) {
            registry.byId.put(entry.satelliteId, entry);
            if (entry.laserBound) {
                registry.laserOwner.put(laserKey(entry.laserDimension, entry.laserPos), entry.satelliteId);
            }
            if (entry.legacyNetworkIdPos != null) {
                registry.legacyNetworkMigrated = false;
            }
        }
        if (registry.byId.values().stream().noneMatch(e -> e.legacyNetworkIdPos != null)) {
            registry.legacyNetworkMigrated = true;
            registry.dataVersion = CURRENT_DATA_VERSION;
        }
        return registry;
    }

    private List<MisakaRelayEntry> snapshotList() {
        return new ArrayList<>(byId.values());
    }

    public static MisakaRelayRegistry get(MinecraftServer server) {
        var registry = Persistence.TYPE.get(server.overworld().getDataStorage()).registry;
        registry.owningServer = server;
        registry.migrateLegacyNetworkIds(server);
        return registry;
    }

    private void migrateLegacyNetworkIds(MinecraftServer server) {
        if (legacyNetworkMigrated) {
            return;
        }
        boolean changed = false;
        var level = server.overworld();
        var networks = MisakaNetworkRegistry.get(server);
        for (var entry : byId.values()) {
            if (entry.legacyNetworkIdPos == null) {
                continue;
            }
            boolean wasPowered = entry.powered;
            if (wasPowered) {
                power.bumpPoweredCount(entry, -1);
            }
            entry.networkId = networks.resolveOrCreate(level, entry.legacyNetworkIdPos);
            entry.legacyNetworkIdPos = null;
            if (wasPowered) {
                power.bumpPoweredCount(entry, +1);
            }
            changed = true;
        }
        legacyNetworkMigrated = true;
        dataVersion = CURRENT_DATA_VERSION;
        if (changed) {
            markPersistentDirty();
        }
    }

    private static final class Persistence extends SavedData {
        private static final Codec<Persistence> CODEC = MisakaRelayRegistry.CODEC.xmap(
                Persistence::new,
                holder -> holder.registry
        );
        private static final SavedDataType<Persistence> TYPE = new SavedDataType<>(
                AcademyCraft.academy("misaka_relay_satellites"),
                Persistence::new,
                CODEC
        );

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            return TYPE.save(this, tag, registries);
        }

        private final MisakaRelayRegistry registry;

        private Persistence() {
            this(new MisakaRelayRegistry());
        }

        private Persistence(MisakaRelayRegistry registry) {
            this.registry = registry;
            registry.bindPersistentDirty(this::setDirty);
        }
    }

    public static long laserKey(@Nullable ResourceKey<Level> dimension, @Nullable BlockPos pos) {
        long dimHash = dimension == null ? 0L : dimension.location().hashCode();
        return (dimHash << 32) ^ (pos == null ? 0L : pos.asLong());
    }

    static long netDimKey(@Nullable UUID networkId, @Nullable ResourceKey<Level> dimension) {
        long dimHash = dimension == null ? 0L : (long) dimension.location().hashCode();
        long netHash = networkId == null
                ? 0L
                : networkId.getMostSignificantBits() ^ networkId.getLeastSignificantBits();
        return netHash ^ (dimHash * 31L);
    }

    public boolean hasActiveRelay(@Nullable UUID networkId, @Nullable ResourceKey<Level> dimension) {
        if (networkId == null || dimension == null) {
            return false;
        }
        return poweredCountByNetDim.getOrDefault(netDimKey(networkId, dimension), 0) > 0;
    }

    public @Nullable MisakaRelayEntry get(@Nullable UUID satelliteId) {
        return satelliteId == null ? null : byId.get(satelliteId);
    }

    public @Nullable UUID laserBoundSatellite(ResourceKey<Level> laserDim, BlockPos laserPos) {
        return laserOwner.get(laserKey(laserDim, laserPos));
    }

    public List<MisakaRelayEntry> listByCabin(@Nullable ResourceKey<Level> cabinDimension, @Nullable BlockPos cabinPos) {
        var list = new ArrayList<MisakaRelayEntry>();
        if (cabinPos == null || cabinDimension == null) {
            return list;
        }
        for (var entry : byId.values()) {
            if (cabinPos.equals(entry.cabinPos) && cabinDimension.equals(entry.cabinDimension)) {
                list.add(entry);
            }
        }
        return list;
    }

    @Deprecated
    public List<MisakaRelayEntry> listByCabin(BlockPos cabinPos) {
        return listByCabin(MisakaSavedDataCodecs.DEFAULT_OVERWORLD, cabinPos);
    }

    public List<MisakaRelayEntry> listByNetwork(@Nullable UUID networkId) {
        var list = new ArrayList<MisakaRelayEntry>();
        if (networkId == null) {
            return list;
        }
        for (var entry : byId.values()) {
            if (networkId.equals(entry.networkId)) {
                list.add(entry);
            }
        }
        return list;
    }

    public List<MisakaRelayEntry> listByDimension(@Nullable ResourceKey<Level> dimension) {
        var list = new ArrayList<MisakaRelayEntry>();
        if (dimension == null) {
            return list;
        }
        for (var entry : byId.values()) {
            if (dimension.equals(entry.dimension)) {
                list.add(entry);
            }
        }
        return list;
    }

    public boolean isReceivingPower(UUID satelliteId) {
        return power.isReceivingPower(satelliteId);
    }

    public boolean isReceivingLivePower(UUID satelliteId) {
        var entry = get(satelliteId);
        return entry != null && entry.laserBound && power.isReceivingPower(satelliteId)
                && (fedThisTick.contains(satelliteId)
                || (!entry.maintenanceOnly && Boolean.TRUE.equals(entry.lastLaserFeed)));
    }

    public void recordLaserFeed(UUID satelliteId, boolean supplying) {
        var entry = get(satelliteId);
        if (entry != null && entry.laserBound && entry.phase == MisakaRelayEntry.Phase.ORBIT
                && !Boolean.valueOf(supplying).equals(entry.lastLaserFeed)) {
            entry.lastLaserFeed = supplying;
            markPersistentDirty();
        }
    }

    public boolean acceptsPowerFeed(UUID satelliteId) {
        return power.acceptsPowerFeed(satelliteId);
    }

    public List<MisakaRelayEntry> all() {
        return List.copyOf(byId.values());
    }

    public boolean needsCrashRecovery(UUID satelliteId) {
        return power.needsCrashRecovery(satelliteId);
    }

    public void feed(UUID satelliteId) {
        power.feed(satelliteId);
    }

    public void feed(UUID satelliteId, boolean recoverCrashDebt) {
        power.feed(satelliteId, recoverCrashDebt);
    }

    public void endTick(@Nullable MinecraftServer server) {
        power.endTick(server);
        if (server != null) {
            MisakaOrbitalStrikeSupport.tickAll(server);
        }
    }

    public boolean scheduleForceCrash(@Nullable MinecraftServer server, UUID satelliteId, int ticks) {
        return scheduleForceCrash(server, satelliteId, ticks, null);
    }

    public boolean scheduleForceCrash(
            @Nullable MinecraftServer server,
            UUID satelliteId,
            int ticks,
            @Nullable UUID initiator
    ) {
        return power.scheduleForceCrash(server, satelliteId, ticks, initiator);
    }

    public boolean cancelForceCrash(@Nullable MinecraftServer server, UUID satelliteId) {
        return power.cancelForceCrash(server, satelliteId);
    }

    public boolean launch(
            MinecraftServer server,
            UUID networkId,
            ResourceKey<Level> dimension,
            boolean hyper,
            BlockPos laserPos,
            ResourceKey<Level> laserDimension,
            BlockPos cabinPos,
            ResourceKey<Level> cabinDimension
    ) {
        return lifecycle.launch(server, networkId, dimension, hyper, laserPos, laserDimension, cabinPos, cabinDimension);
    }

    public boolean retargetNetwork(@Nullable MinecraftServer server, UUID satelliteId, UUID newNetworkId) {
        return lifecycle.retargetNetwork(server, satelliteId, newNetworkId);
    }

    public boolean rebindLaser(
            @Nullable MinecraftServer server,
            UUID satelliteId,
            BlockPos newLaserPos,
            ResourceKey<Level> newLaserDimension
    ) {
        return lifecycle.rebindLaser(server, satelliteId, newLaserPos, newLaserDimension);
    }

    public void completeLaunch(@Nullable MinecraftServer server, UUID satelliteId) {
        lifecycle.completeLaunch(server, satelliteId);
    }

    public void unbindLaser(@Nullable MinecraftServer server, UUID satelliteId) {
        lifecycle.unbindLaser(server, satelliteId);
    }

    public void beginCrash(@Nullable MinecraftServer server, UUID satelliteId) {
        lifecycle.beginCrash(server, satelliteId);
    }

    public void completeCrash(@Nullable MinecraftServer server, UUID satelliteId) {
        MisakaOrbitalStrikeSupport.cancel(server, satelliteId);
        lifecycle.completeCrash(server, satelliteId);
    }

    public MisakaOrbitalStrikeSupport.BeginResult beginOrbitalStrike(
            MinecraftServer server,
            UUID satelliteId,
            BlockPos target,
            @Nullable ServerPlayer designator
    ) {
        return MisakaOrbitalStrikeSupport.begin(server, satelliteId, target, designator);
    }

    public void onLaserRemoved(@Nullable MinecraftServer server, ResourceKey<Level> laserDim, BlockPos laserPos) {
        lifecycle.onLaserRemoved(server, laserDim, laserPos);
    }

    public void testingCompleteLaunch(UUID satelliteId) {
        completeLaunch(null, satelliteId);
    }

    public void testingBeginCrashPhaseOnly(UUID satelliteId) {
        var entry = get(satelliteId);
        if (entry == null || entry.phase == MisakaRelayEntry.Phase.CRASHING) {
            return;
        }
        if (entry.powered) {
            entry.powered = false;
            power.bumpPoweredCount(entry, -1);
        }
        if (entry.laserBound) {
            laserOwner.remove(laserKey(entry.laserDimension, entry.laserPos));
            entry.laserBound = false;
        }
        entry.phase = MisakaRelayEntry.Phase.CRASHING;
        entry.entityUuid = null;
    }

    public void testingClear() {
        byId.clear();
        laserOwner.clear();
        poweredCountByNetDim.clear();
        fedThisTick.clear();
        recoveryFedThisTick.clear();
        respawnCheckTick = 0;
    }

    public void testingPutPowered(MisakaRelayEntry entry) {
        byId.put(entry.satelliteId, entry);
        entry.laserBound = true;
        laserOwner.put(laserKey(entry.laserDimension, entry.laserPos), entry.satelliteId);
        entry.powered = true;
        entry.phase = MisakaRelayEntry.Phase.ORBIT;
        power.bumpPoweredCount(entry, +1);
    }

    public void testingPutOrbit(MisakaRelayEntry entry) {
        byId.put(entry.satelliteId, entry);
        entry.laserBound = true;
        laserOwner.put(laserKey(entry.laserDimension, entry.laserPos), entry.satelliteId);
        entry.powered = false;
        entry.phase = MisakaRelayEntry.Phase.ORBIT;
        entry.unpoweredTicks = 0;
    }

    public void testingEndTick(int crashTimeoutTicks) {
        power.testingEndTick(crashTimeoutTicks);
    }
}
