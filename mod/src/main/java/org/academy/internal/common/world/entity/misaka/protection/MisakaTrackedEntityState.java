package org.academy.internal.common.world.entity.misaka.protection;

import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;

import java.util.Set;

public interface MisakaTrackedEntityState {
    Entity academy$trackedEntity();

    ServerEntity academy$serverEntity();

    Set<ServerPlayerConnection> academy$seenBy();

    int academy$effectiveRange();
}
