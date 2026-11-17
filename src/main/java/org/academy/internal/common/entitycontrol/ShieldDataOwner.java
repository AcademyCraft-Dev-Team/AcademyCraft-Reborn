package org.academy.internal.common.entitycontrol;

import net.minecraft.world.entity.Entity;

/** Binds a proven non-living shield storage item to its entity. */
public interface ShieldDataOwner {
    void academy$bindShieldOwner(Entity owner);
}
