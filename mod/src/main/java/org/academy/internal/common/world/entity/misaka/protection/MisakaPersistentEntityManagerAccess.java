package org.academy.internal.common.world.entity.misaka.protection;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.world.level.entity.Visibility;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;

import java.util.Set;
import java.util.UUID;

public interface MisakaPersistentEntityManagerAccess {
    Set<UUID> academy$getKnownUuids();

    Long2ObjectMap<Visibility> academy$getChunkVisibility();

    void academy$repairMisaka(MisakaSisterEntity sister);
}
