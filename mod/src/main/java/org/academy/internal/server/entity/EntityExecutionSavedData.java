package org.academy.internal.server.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.academy.api.common.data.SavedDataType;
import org.academy.AcademyCraft;
import org.academy.internal.server.world.level.storage.MisakaSavedDataCodecs;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class EntityExecutionSavedData extends SavedData {
    public record Tombstone(UUID targetId, UUID executionId, Map<String, String> controllers) {
        public static final Codec<Tombstone> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                MisakaSavedDataCodecs.UUID_STRING_CODEC.fieldOf("target").forGetter(Tombstone::targetId),
                MisakaSavedDataCodecs.UUID_STRING_CODEC.fieldOf("execution").forGetter(Tombstone::executionId),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("controllers", Map.of())
                        .forGetter(Tombstone::controllers)
        ).apply(instance, Tombstone::new));

        public Tombstone {
            controllers = Map.copyOf(controllers);
        }
    }

    public static final Codec<EntityExecutionSavedData> CODEC = Tombstone.CODEC.listOf().xmap(
            EntityExecutionSavedData::new, data -> List.copyOf(data.tombstones.values()));
    public static final SavedDataType<EntityExecutionSavedData> TYPE = new SavedDataType<>(
            AcademyCraft.academy("entity_execution"), EntityExecutionSavedData::new, CODEC);

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        return TYPE.save(this, tag, registries);
    }
    private final Map<UUID, Tombstone> tombstones = new HashMap<>();

    public EntityExecutionSavedData() {
    }

    private EntityExecutionSavedData(List<Tombstone> saved) {
        saved.forEach(entry -> tombstones.put(entry.targetId(), entry));
    }

    public static EntityExecutionSavedData get(MinecraftServer server) {
        return TYPE.get(server.overworld().getDataStorage());
    }

    public boolean contains(UUID targetId) {
        return tombstones.containsKey(targetId);
    }

    public List<Tombstone> tombstones() {
        return List.copyOf(tombstones.values());
    }

    public void put(Tombstone tombstone) {
        if (!tombstone.equals(tombstones.put(tombstone.targetId(), tombstone))) setDirty();
    }
}
