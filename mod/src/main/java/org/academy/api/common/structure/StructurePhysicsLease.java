package org.academy.api.common.structure;

import java.util.Optional;
import java.util.UUID;

public interface StructurePhysicsLease extends AutoCloseable {
    int MAX_DURATION_TICKS = 200;

    enum State {
        ACTIVE,
        RELEASED,
        EXPIRED,
        INVALIDATED
    }

    StructureRef reference();

    UUID controllerId();

    State state();

    int remainingTicks();

    Optional<StructurePhysicsControl> control();

    void setControl(StructurePhysicsControl control);

    void renew(int durationTicks);

    @Override
    void close();
}
