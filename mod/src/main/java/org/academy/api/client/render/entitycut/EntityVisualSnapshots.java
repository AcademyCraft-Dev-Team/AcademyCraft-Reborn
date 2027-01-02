package org.academy.api.client.render.entitycut;

import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyVisualServices;

import java.util.Optional;

public final class EntityVisualSnapshots {
    private EntityVisualSnapshots() {
    }

    public static Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick) {
        return AcademyVisualServices.capture(entity, partialTick);
    }
}
