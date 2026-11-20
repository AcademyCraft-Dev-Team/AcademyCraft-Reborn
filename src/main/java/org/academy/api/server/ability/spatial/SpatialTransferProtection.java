package org.academy.api.server.ability.spatial;

import net.minecraft.world.entity.Entity;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

/** Read-only server admission queries. Querying protection never settles defense CP. */
public final class SpatialTransferProtection {
    private SpatialTransferProtection() {}

    /** Includes vector defense, imprisonment, temporal protection and darkmatter suppression. */
    public static boolean isTeleportBlocked(Entity source, Entity target) {
        return EntityMotionGuard.wouldBlockTeleportFrom(source, target);
    }
}
