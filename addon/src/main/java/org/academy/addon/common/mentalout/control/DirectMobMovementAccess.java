package org.academy.addon.common.mentalout.control;

import net.minecraft.world.phys.Vec3;

public interface DirectMobMovementAccess {
    void academy$moveDirectly(Vec3 destination, double speedModifier);

    void academy$stopDirectMovement();
}
