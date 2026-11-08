package org.academy.api.client.render.entitycut.physics;

import net.minecraft.world.phys.AABB;

import java.util.List;

/** Static terrain boxes intersecting the requested swept world bounds, on the client thread. */
@FunctionalInterface
public interface CollisionWorld {
    List<AABB> collisionBoxes(AABB worldBounds);
}
