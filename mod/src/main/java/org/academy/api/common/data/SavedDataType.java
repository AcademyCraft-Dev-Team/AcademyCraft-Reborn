package org.academy.api.common.data;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

import java.util.function.Supplier;

public final class SavedDataType<T extends SavedData> {
    private final String name;
    private final SavedData.Factory<T> factory;
    private final Codec<T> codec;

    public SavedDataType(ResourceLocation id, Supplier<T> constructor, Codec<T> codec) {
        this.name = id.toDebugFileName();
        this.factory = new SavedData.Factory<>(constructor, this::load);
        this.codec = codec;
    }

    public T get(DimensionDataStorage storage) {
        return storage.computeIfAbsent(factory, name);
    }

    public void set(DimensionDataStorage storage, T value) {
        storage.set(name, value);
    }

    T load(CompoundTag tag, HolderLookup.Provider registries) {
        var ops = registries.createSerializationContext(NbtOps.INSTANCE);
        var payload = tag.get("$payload");
        return codec.parse(ops, payload == null ? tag : payload).getOrThrow();
    }

    public CompoundTag save(T data, CompoundTag tag, HolderLookup.Provider registries) {
        var ops = registries.createSerializationContext(NbtOps.INSTANCE);
        var payload = codec.encodeStart(ops, data).getOrThrow();
        if (payload instanceof CompoundTag compound && !compound.contains("$payload")) return tag.merge(compound);
        tag.put("$payload", payload);
        return tag;
    }
}
