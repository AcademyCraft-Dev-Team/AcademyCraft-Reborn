package org.academy.internal.server.world.level.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

public final class MisakaRelayEntry {
    public static String shortId(@Nullable UUID id) {
        if (id == null) {
            return "";
        }
        String raw = id.toString().replace("-", "");
        return raw.length() >= 8 ? raw.substring(0, 8) : raw;
    }

    public enum StrikeMode {
        IDLE,
        APPROACHING,
        FIRING,
        RETURNING
    }

    public enum Phase {
        ORBIT,
        LAUNCHING,
        CRASHING;

        public static final Codec<Phase> CODEC = Codec.STRING.xmap(
                name -> {
                    try {
                        return Phase.valueOf(name);
                    } catch (IllegalArgumentException ex) {
                        return ORBIT;
                    }
                },
                Enum::name
        );

        public boolean isActive() {
            return this == ORBIT || this == LAUNCHING;
        }
    }

    private record LoadedNetworkId(UUID networkId, @Nullable BlockPos legacyPos) {
        static final Codec<LoadedNetworkId> CODEC = Codec.STRING.flatXmap(
                value -> {
                    try {
                        return DataResult.success(new LoadedNetworkId(UUID.fromString(value), null));
                    } catch (IllegalArgumentException ignored) {
                    }
                    try {
                        var parts = value.split(",");
                        if (parts.length != 3) {
                            return DataResult.error(() -> "Invalid network_id: " + value);
                        }
                        var pos = new BlockPos(
                                Integer.parseInt(parts[0].trim()),
                                Integer.parseInt(parts[1].trim()),
                                Integer.parseInt(parts[2].trim())
                        );
                        return DataResult.success(new LoadedNetworkId(new UUID(0L, pos.asLong()), pos));
                    } catch (NumberFormatException ex) {
                        return DataResult.error(() -> "Invalid network_id: " + value);
                    }
                },
                loaded -> DataResult.success(loaded.networkId.toString())
        );
    }

    public static final Codec<MisakaRelayEntry> ENTRY_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            MisakaSavedDataCodecs.UUID_STRING_CODEC.fieldOf("satellite_id").forGetter(e -> e.satelliteId),
            LoadedNetworkId.CODEC.fieldOf("network_id").forGetter(e ->
                    new LoadedNetworkId(e.networkId, e.legacyNetworkIdPos)),
            MisakaSavedDataCodecs.BLOCK_POS_STRING_CODEC.optionalFieldOf("network_id_pos")
                    .forGetter(e -> Optional.ofNullable(e.legacyNetworkIdPos)),
            MisakaSavedDataCodecs.DIMENSION_CODEC.fieldOf("dimension").forGetter(e -> e.dimension),
            Codec.BOOL.fieldOf("hyper").forGetter(e -> e.hyper),
            MisakaSavedDataCodecs.BLOCK_POS_STRING_CODEC.fieldOf("laser_pos").forGetter(e -> e.laserPos),
            MisakaSavedDataCodecs.DIMENSION_CODEC.fieldOf("laser_dimension").forGetter(e -> e.laserDimension),
            MisakaSavedDataCodecs.BLOCK_POS_STRING_CODEC.fieldOf("cabin_pos").forGetter(e -> e.cabinPos),
            MisakaSavedDataCodecs.DIMENSION_CODEC.optionalFieldOf("cabin_dimension", MisakaSavedDataCodecs.DEFAULT_OVERWORLD).forGetter(e -> e.cabinDimension),
            MisakaSavedDataCodecs.UUID_STRING_CODEC.optionalFieldOf("entity_uuid").forGetter(e -> Optional.ofNullable(e.entityUuid)),
            Phase.CODEC.fieldOf("phase").orElse(Phase.ORBIT).forGetter(e -> e.phase),
            Codec.BOOL.fieldOf("laser_bound").orElse(true).forGetter(e -> e.laserBound),
            Codec.BOOL.optionalFieldOf("last_laser_feed").forGetter(e -> Optional.ofNullable(e.lastLaserFeed))
    ).apply(instance, (id, networkIdLoad, networkIdPos, dimension, hyper, laserPos, laserDimension, cabinPos, cabinDimension, entityUuid, phase, laserBound, lastLaserFeed) -> {
        BlockPos legacy = networkIdLoad.legacyPos();
        if (legacy == null) {
            legacy = networkIdPos.orElse(null);
        }
        UUID networkId = networkIdLoad.networkId();
        if (legacy != null && networkIdLoad.legacyPos() == null && networkIdPos.isPresent()) {

            legacy = null;
        }
        var entry = new MisakaRelayEntry(
                id, networkId, dimension, hyper, laserPos, laserDimension, cabinPos, cabinDimension,
                entityUuid.orElse(null), phase, laserBound
        );
        entry.legacyNetworkIdPos = legacy;
        entry.lastLaserFeed = lastLaserFeed.orElse(null);
        return entry;
    }));

    public final UUID satelliteId;
    public UUID networkId;

    public @Nullable BlockPos legacyNetworkIdPos;
    public ResourceKey<Level> dimension;
    public boolean hyper;

    public BlockPos laserPos;
    public ResourceKey<Level> laserDimension;
    public BlockPos cabinPos;

    public ResourceKey<Level> cabinDimension;
    public @Nullable UUID entityUuid;
    public Phase phase;

    public boolean laserBound;

    @Nullable Boolean lastLaserFeed = false;

    public transient boolean powered;
    transient boolean maintenanceOnly;

    public transient int unpoweredTicks;

    public transient int forceCrashCountdownTicks;

    public transient StrikeMode strikeMode = StrikeMode.IDLE;
    public transient @Nullable BlockPos strikeTarget;
    public transient boolean strikeTerrainTarget = true;
    public transient int strikeTicks;
    public transient int strikeCooldownTicks;
    public transient @Nullable UUID strikeProxyUuid;
    public transient @Nullable UUID strikeDesignatorPlayer;
    public transient int strikeLavaReplacements;
    public transient @Nullable Vec3 strikeApproachFrom;

    public transient @Nullable UUID forceCrashInitiator;

    public MisakaRelayEntry(
            UUID satelliteId,
            UUID networkId,
            ResourceKey<Level> dimension,
            boolean hyper,
            BlockPos laserPos,
            ResourceKey<Level> laserDimension,
            BlockPos cabinPos,
            @Nullable UUID entityUuid,
            Phase phase
    ) {
        this(satelliteId, networkId, dimension, hyper, laserPos, laserDimension, cabinPos, MisakaSavedDataCodecs.DEFAULT_OVERWORLD, entityUuid, phase, true);
    }

    public MisakaRelayEntry(
            UUID satelliteId,
            @Nullable UUID networkId,
            ResourceKey<Level> dimension,
            boolean hyper,
            BlockPos laserPos,
            ResourceKey<Level> laserDimension,
            BlockPos cabinPos,
            @Nullable ResourceKey<Level> cabinDimension,
            @Nullable UUID entityUuid,
            @Nullable Phase phase,
            boolean laserBound
    ) {
        this.satelliteId = satelliteId;
        this.networkId = networkId == null ? new UUID(0L, 0L) : networkId;
        this.dimension = dimension;
        this.hyper = hyper;
        this.laserPos = laserPos.immutable();
        this.laserDimension = laserDimension;
        this.cabinPos = cabinPos.immutable();
        this.cabinDimension = cabinDimension == null ? MisakaSavedDataCodecs.DEFAULT_OVERWORLD : cabinDimension;
        this.entityUuid = entityUuid;
        this.phase = phase == null ? Phase.ORBIT : phase;
        this.laserBound = laserBound;
    }

    public MisakaRelayEntry(
            UUID satelliteId,
            UUID networkId,
            ResourceKey<Level> dimension,
            boolean hyper,
            BlockPos laserPos,
            ResourceKey<Level> laserDimension,
            BlockPos cabinPos,
            @Nullable UUID entityUuid,
            Phase phase,
            boolean laserBound
    ) {
        this(satelliteId, networkId, dimension, hyper, laserPos, laserDimension, cabinPos, MisakaSavedDataCodecs.DEFAULT_OVERWORLD, entityUuid, phase, laserBound);
    }
}
