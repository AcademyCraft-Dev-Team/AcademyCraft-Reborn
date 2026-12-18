package org.academy.api.client.render.entitycut;

import org.academy.AcademyVisualServices;

import net.minecraft.world.entity.LivingEntity;

import java.util.Optional;

public final class EntityVisualSnapshots {
    private EntityVisualSnapshots() {}

    public static Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick) {
        return AcademyVisualServices.capture(entity, partialTick);
    }
}
