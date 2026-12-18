package org.academy.api.client.render.entitycut.physics;

import net.minecraft.world.phys.AABB;

import java.util.List;

@FunctionalInterface
public interface CollisionWorld {
    List<AABB> collisionBoxes(AABB worldBounds);
}
