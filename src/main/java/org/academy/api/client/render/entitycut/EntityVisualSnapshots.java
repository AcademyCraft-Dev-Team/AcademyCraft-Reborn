package org.academy.api.client.render.entitycut;

import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.client.render.entitycut.EntitySnapshotCapture;

import java.util.Optional;

/** Detached, posed entity geometry shared by frozen presentations and cutting effects. */
public final class EntityVisualSnapshots {
    private EntityVisualSnapshots() {}

    public static Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick) {
        return EntitySnapshotCapture.capture(entity, partialTick);
    }
}
