package org.academy.api.server.time;

import java.util.UUID;

/**
 * An owner-bound server-thread timeline. Samples are taken once per physical server tick,
 * after rate-scaled simulation. Only the opt-in WORLD profile changes non-motion state.
 */
public interface TemporalTimeline extends AutoCloseable {
    int MAX_TICKS = 200;
    double MAX_RADIUS = 64;
    int MAX_TIMELINES_PER_DIMENSION = 8;
    int MAX_REGION_ENTITIES = 256;
    int MAX_DIMENSION_ENTITIES = 2048;
    double MIN_SPEED = 0.25;
    double MAX_SPEED = 4;

    enum Mode { RECORDING, REWINDING, PAUSED, CLOSED }

    enum Profile {
        /** Motion and presentation only. */
        MOTION,
        /** Also rewind supported living state, item arrangements, lifecycles, adapters and area block edits. */
        WORLD
    }

    UUID id();
    TemporalScope scope();
    Mode mode();
    int availableTicks();

    default Profile profile() { return Profile.MOTION; }

    /** Cumulative refused state changes, e.g. missing drops or changed inventory contents. */
    default int skippedChanges() { return 0; }

    /**
     * Plays up to {@code ticks} recorded intervals at the given positive speed, then pauses.
     * Returns the scheduled interval count, or zero if no history is available.
     */
    int rewind(int ticks, double speed);

    /** Holds the current state without consuming more history. */
    void pause();

    /** Discards the traversed future and continues recording from the current state. */
    void resume();

    /** Stops recording/playback and releases only this timeline's pause. */
    @Override
    void close();
}
