package org.academy.api.client.render.entitycut;

import net.minecraft.world.entity.LivingEntity;

import java.util.Optional;

/** Client render-thread adapter. Empty means unsupported; never retain live model/render-state references. */
@FunctionalInterface
public interface EntityVisualSnapshotProvider {
    Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick);
}
