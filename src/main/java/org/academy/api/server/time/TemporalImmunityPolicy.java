package org.academy.api.server.time;

/** Which contributions from the lease's selected sources an entity may ignore. */
public enum TemporalImmunityPolicy {
    /** The original contract: positive time scales still apply. */
    HARD_PAUSE,
    /** Ignore both zero pauses and positive slowdown/acceleration contributions. */
    ALL_RATES
}
