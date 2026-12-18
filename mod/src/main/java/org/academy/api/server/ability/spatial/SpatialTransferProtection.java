package org.academy.api.server.ability.spatial;

import net.minecraft.world.entity.Entity;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

public final class SpatialTransferProtection {
    private SpatialTransferProtection() {}

    public static boolean isTeleportBlocked(Entity source, Entity target) {
        return EntityMotionGuard.wouldBlockTeleportFrom(source, target);
    }
}
