package org.academy.api.common.data;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;

public record TagWriter(HolderLookup.Provider registries, CompoundTag tag) {
    public TagWriter(HolderLookup.Provider registries) {
        this(registries, new CompoundTag());
    }

    public <T> void store(String name, Codec<T> codec, T value) {
        tag.put(name, codec.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), value).getOrThrow());
    }

    public TagWriter child(String name) {
        var child = new TagWriter(registries);
        tag.put(name, child.tag());
        return child;
    }

    public Children childrenList(String name) {
        var values = new ListTag();
        tag.put(name, values);
        return new Children(registries, values);
    }

    public record Children(HolderLookup.Provider registries, ListTag values) {
        public TagWriter addChild() {
            var child = new TagWriter(registries);
            values.add(child.tag());
            return child;
        }
    }

    public void putString(String name, String value) {
        tag.putString(name, value);
    }

    public void putInt(String name, int value) {
        tag.putInt(name, value);
    }

    public void putLong(String name, long value) {
        tag.putLong(name, value);
    }

    public void putBoolean(String name, boolean value) {
        tag.putBoolean(name, value);
    }

    public void putFloat(String name, float value) {
        tag.putFloat(name, value);
    }

    public void putDouble(String name, double value) {
        tag.putDouble(name, value);
    }

    public void putByte(String name, byte value) {
        tag.putByte(name, value);
    }
}
