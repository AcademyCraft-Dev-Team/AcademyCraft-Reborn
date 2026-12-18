package org.academy.api.client.render.entitycut;

import net.minecraft.world.entity.LivingEntity;

import java.util.Optional;

@FunctionalInterface
public interface EntityVisualSnapshotProvider {
    Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick);
}
