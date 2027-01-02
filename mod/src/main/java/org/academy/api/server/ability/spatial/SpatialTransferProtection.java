package org.academy.api.server.ability.spatial;

import net.minecraft.world.entity.Entity;
import org.academy.AcademyServices;

public final class SpatialTransferProtection {
    private SpatialTransferProtection() {
    }

    public static boolean isTeleportBlocked(Entity source, Entity target) {
        return AcademyServices.COMBAT.blocksTeleport(source, target);
    }
}
