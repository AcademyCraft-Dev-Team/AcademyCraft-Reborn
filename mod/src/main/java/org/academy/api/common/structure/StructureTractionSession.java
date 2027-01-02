package org.academy.api.common.structure;

import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public interface StructureTractionSession extends AutoCloseable {
    StructureRef reference();

    UUID runtimeId();

    Vec3 localPoint();

    Vec3 worldPoint();

    Vec3 targetPosition();

    StructureTraction.Status status();

    StructureTraction.Status update(Vec3 targetPosition, Vec3 targetVelocity);

    @Override
    void close();
}
