package org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.serialization;

import org.academy.internal.common.structure.sable.reflect.SableType;

@SableType("dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData")
public interface SubLevelData extends org.academy.internal.common.structure.sable.reflect.SableView {
    static SubLevelData fromTag(net.minecraft.nbt.CompoundTag tag) {
        return SubLevelSerializer.fromData(tag);
    }

    java.util.UUID uuid();
    org.academy.internal.common.structure.sable.reflect.api.companion.math.BoundingBox3d bounds();
    org.academy.internal.common.structure.sable.reflect.api.companion.math.Pose3d pose();
    java.util.List<java.util.UUID> dependencies();
    net.minecraft.nbt.CompoundTag fullTag();
    boolean equals(java.lang.Object a0);
    int hashCode();
    java.lang.String toString();
}
