package org.academy.api.common.data;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;

import java.util.List;
import java.util.Optional;

public record TagReader(HolderLookup.Provider registries, CompoundTag tag) {
    public <T> Optional<T> read(String name, Codec<T> codec) {
        var value = tag.get(name);
        if (value == null) return Optional.empty();
        return codec.parse(registries.createSerializationContext(NbtOps.INSTANCE), value).result();
    }

    public Optional<TagReader> child(String name) {
        return tag.contains(name, Tag.TAG_COMPOUND) ? Optional.of(childOrEmpty(name)) : Optional.empty();
    }

    public TagReader childOrEmpty(String name) {
        return new TagReader(registries, tag.getCompound(name));
    }

    public Optional<List<TagReader>> childrenList(String name) {
        return tag.contains(name, Tag.TAG_LIST) ? Optional.of(childrenListOrEmpty(name)) : Optional.empty();
    }

    public List<TagReader> childrenListOrEmpty(String name) {
        return tag.getList(name, Tag.TAG_COMPOUND).stream()
                .map(value -> new TagReader(registries, (CompoundTag) value)).toList();
    }

    public Optional<String> getString(String name) {
        return tag.contains(name, Tag.TAG_STRING) ? Optional.of(tag.getString(name)) : Optional.empty();
    }

    public Optional<Long> getLong(String name) {
        return tag.contains(name, Tag.TAG_ANY_NUMERIC) ? Optional.of(tag.getLong(name)) : Optional.empty();
    }

    public Optional<Integer> getInt(String name) {
        return tag.contains(name, Tag.TAG_ANY_NUMERIC) ? Optional.of(tag.getInt(name)) : Optional.empty();
    }

    public int getIntOr(String name, int fallback) {
        return tag.contains(name, Tag.TAG_ANY_NUMERIC) ? tag.getInt(name) : fallback;
    }

    public long getLongOr(String name, long fallback) {
        return tag.contains(name, Tag.TAG_ANY_NUMERIC) ? tag.getLong(name) : fallback;
    }

    public boolean getBooleanOr(String name, boolean fallback) {
        return tag.contains(name, Tag.TAG_ANY_NUMERIC) ? tag.getBoolean(name) : fallback;
    }

    public float getFloatOr(String name, float fallback) {
        return tag.contains(name, Tag.TAG_ANY_NUMERIC) ? tag.getFloat(name) : fallback;
    }

    public double getDoubleOr(String name, double fallback) {
        return tag.contains(name, Tag.TAG_ANY_NUMERIC) ? tag.getDouble(name) : fallback;
    }

    public byte getByteOr(String name, byte fallback) {
        return tag.contains(name, Tag.TAG_ANY_NUMERIC) ? tag.getByte(name) : fallback;
    }
}
