package org.academy.api.common.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Optional;

public final class TagValues {
    private TagValues() {
    }

    public static Optional<Boolean> getBoolean(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? Optional.of(tag.getBoolean(key)) : Optional.empty();
    }

    public static Optional<Byte> getByte(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? Optional.of(tag.getByte(key)) : Optional.empty();
    }

    public static Optional<CompoundTag> getCompound(CompoundTag tag, String key) {
        return tag.get(key) instanceof CompoundTag value ? Optional.of(value) : Optional.empty();
    }

    public static Optional<Double> getDouble(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? Optional.of(tag.getDouble(key)) : Optional.empty();
    }

    public static Optional<Integer> getInt(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? Optional.of(tag.getInt(key)) : Optional.empty();
    }

    public static Optional<ListTag> getList(CompoundTag tag, String key) {
        return tag.get(key) instanceof ListTag value ? Optional.of(value) : Optional.empty();
    }

    public static Optional<Long> getLong(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? Optional.of(tag.getLong(key)) : Optional.empty();
    }

    public static Optional<String> getString(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_STRING) ? Optional.of(tag.getString(key)) : Optional.empty();
    }
}
