package org.academy.api.server.time;

import java.util.Set;
import java.util.UUID;

public interface TemporalImmunityLease extends AutoCloseable {
    UUID entityId();

    Set<TemporalPauseSource> sources();

    default TemporalImmunityPolicy policy() {
        return TemporalImmunityPolicy.HARD_PAUSE;
    }

    boolean isActive();

    @Override
    void close();
}
