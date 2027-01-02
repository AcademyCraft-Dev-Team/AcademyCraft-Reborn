package org.academy.api.common.structure;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.UUID;

public interface StructurePhysicsRegion extends AutoCloseable {
    UUID id();

    AABB bounds();

    Status status();

    String diagnostic();

    boolean hasActiveControl();

    void attach(StructureHandle handle);

    boolean detach(StructureRef reference);

    Optional<StructureMotionState> motion(StructureRef reference);

    void setVelocity(StructureRef reference, Vec3 linear, Vec3 angular);

    void applyImpulse(StructureRef reference, Vec3 impulse, Vec3 worldPoint);

    void setControl(StructureRef reference, StructurePhysicsControl control);

    Optional<StructurePhysicsControl> control(StructureRef reference);

    boolean clearControl(StructureRef reference);

    Optional<StructurePhysicsLease> acquireControl(StructureRef reference, UUID controllerId,
                                                   StructurePhysicsControl control, int durationTicks);

    Optional<StructurePhysicsLease> acquireEntityControl(StructureRef reference, Entity actor, UUID controllerId,
                                                         StructurePhysicsControl control, int durationTicks);

    boolean rebind(AABB bounds);

    @Override
    void close();

    enum Status {
        READY,
        PAUSED,
        FAILED,
        CLOSED
    }
}
