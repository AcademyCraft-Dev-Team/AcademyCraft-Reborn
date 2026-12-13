package org.academy.api.server.time;

import java.util.UUID;

/**
 * An owner-bound server-thread timeline. Samples are taken once per physical server tick,
 * after rate-scaled simulation. No inventory, damage, spawn or block transactions are undone.
 */
public interface TemporalTimeline extends AutoCloseable {
    int MAX_TICKS = 200;
    double MAX_RADIUS = 64;
    double MIN_SPEED = 0.25;
    double MAX_SPEED = 4;

    enum Mode { RECORDING, REWINDING, PAUSED, CLOSED }

    UUID id();
    TemporalScope scope();
    Mode mode();
    int availableTicks();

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
