package org.academy.internal.server.world.level.storage;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.academy.api.common.data.SavedDataType;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class MisakaPlayerDeviceAllocations extends SavedData {
    private static final Codec<Map<ResourceLocation, Integer>> DEVICE_MAP_CODEC =
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.INT).xmap(
                    MisakaPlayerDeviceAllocations::sanitizeDeviceMap,
                    map -> map
            );

    public static final Codec<MisakaPlayerDeviceAllocations> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(MisakaSavedDataCodecs.UUID_STRING_CODEC, DEVICE_MAP_CODEC)
                    .fieldOf("players")
                    .forGetter(data -> data.byPlayer)
    ).apply(instance, MisakaPlayerDeviceAllocations::new));

    public static final SavedDataType<MisakaPlayerDeviceAllocations> SAVED_DATA_TYPE = new SavedDataType<>(
            AcademyCraft.academy("misaka_player_device_allocations"),
            MisakaPlayerDeviceAllocations::new,
            CODEC
    );

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        return SAVED_DATA_TYPE.save(this, tag, registries);
    }

    private final Map<UUID, Map<ResourceLocation, Integer>> byPlayer;

    public MisakaPlayerDeviceAllocations() {
        this.byPlayer = new HashMap<>();
    }

    private MisakaPlayerDeviceAllocations(Map<UUID, Map<ResourceLocation, Integer>> byPlayer) {
        this.byPlayer = new HashMap<>();
        if (byPlayer != null) {
            byPlayer.forEach((uuid, map) -> {
                if (uuid != null) {
                    this.byPlayer.put(uuid, sanitizeDeviceMap(map));
                }
            });
        }
    }

    private static Map<ResourceLocation, Integer> sanitizeDeviceMap(Map<ResourceLocation, Integer> raw) {
        var out = new LinkedHashMap<ResourceLocation, Integer>();
        if (raw == null) {
            return out;
        }
        int sum = 0;
        for (var entry : raw.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            int value = Math.clamp(entry.getValue(), 0, 100);
            if (value <= 0) {
                continue;
            }
            if (sum + value > 100) {
                value = 100 - sum;
            }
            out.put(entry.getKey(), value);
            sum += value;
            if (sum >= 100) {
                break;
            }
        }
        return out;
    }

    public static MisakaPlayerDeviceAllocations get(MinecraftServer server) {
        return SAVED_DATA_TYPE.get(server.overworld().getDataStorage());
    }

    public boolean neverConfigured(@Nullable UUID playerUuid) {
        if (playerUuid == null) {
            return true;
        }
        var map = byPlayer.get(playerUuid);
        return map == null || map.isEmpty();
    }

    public int lastPercent(@Nullable UUID playerUuid, @Nullable ResourceLocation deviceId) {
        if (playerUuid == null || deviceId == null) {
            return 0;
        }
        var map = byPlayer.get(playerUuid);
        if (map == null) {
            return 0;
        }
        return map.getOrDefault(deviceId, 0);
    }

    public Map<ResourceLocation, Integer> lastPercents(@Nullable UUID playerUuid) {
        if (playerUuid == null) {
            return Map.of();
        }
        var map = byPlayer.get(playerUuid);
        return map == null ? Map.of() : Map.copyOf(map);
    }

    public void setLastPercents(@Nullable UUID playerUuid, Map<ResourceLocation, Integer> percents) {
        if (playerUuid == null) {
            return;
        }
        var sanitized = sanitizeDeviceMap(percents);
        if (sanitized.isEmpty()) {
            byPlayer.remove(playerUuid);
        } else {
            byPlayer.put(playerUuid, new LinkedHashMap<>(sanitized));
        }
        setDirty();
    }

    public void setLastPercent(@Nullable UUID playerUuid, @Nullable ResourceLocation deviceId, int percent) {
        if (playerUuid == null || deviceId == null) {
            return;
        }
        var current = new LinkedHashMap<>(lastPercents(playerUuid));
        if (percent <= 0) {
            current.remove(deviceId);
        } else {
            current.put(deviceId, percent);
        }
        setLastPercents(playerUuid, current);
    }
}
