package org.academy.internal.server.world.level.storage;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.academy.api.common.data.SavedDataType;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class MisakaEquipmentChargingData extends SavedData {
    public record Settings(Optional<UUID> networkId, boolean enabled) {
        public static final Settings DEFAULT = new Settings(Optional.empty(), false);
        public static final Codec<Settings> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                MisakaSavedDataCodecs.UUID_STRING_CODEC.optionalFieldOf("network_id").forGetter(Settings::networkId),
                Codec.BOOL.optionalFieldOf("enabled", false).forGetter(Settings::enabled)
        ).apply(instance, Settings::new));
    }

    public static final Codec<MisakaEquipmentChargingData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(MisakaSavedDataCodecs.UUID_STRING_CODEC, Settings.CODEC)
                    .optionalFieldOf("players", Map.of()).forGetter(data -> Map.copyOf(data.players))
    ).apply(instance, MisakaEquipmentChargingData::new));

    public static final SavedDataType<MisakaEquipmentChargingData> TYPE = new SavedDataType<>(
            AcademyCraft.academy("misaka_equipment_charging"), MisakaEquipmentChargingData::new, CODEC);

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        return TYPE.save(this, tag, registries);
    }

    private final Map<UUID, Settings> players = new HashMap<>();

    public MisakaEquipmentChargingData() {
    }

    private MisakaEquipmentChargingData(Map<UUID, Settings> players) {
        this.players.putAll(players);
    }

    public static MisakaEquipmentChargingData get(MinecraftServer server) {
        return TYPE.get(server.overworld().getDataStorage());
    }

    public Settings settings(UUID player) {
        return players.getOrDefault(player, Settings.DEFAULT);
    }

    public void configure(UUID player, @Nullable UUID networkId, boolean enabled) {
        var next = new Settings(Optional.ofNullable(networkId), enabled);
        if (!next.equals(settings(player))) {
            players.put(player, next);
            setDirty();
        }
    }
}
