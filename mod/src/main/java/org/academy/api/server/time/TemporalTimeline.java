package org.academy.api.server.time;

import java.util.UUID;

public interface TemporalTimeline extends AutoCloseable {
    int MAX_TICKS = 200;
    double MAX_RADIUS = 64;
    int MAX_TIMELINES_PER_DIMENSION = 8;
    int MAX_REGION_ENTITIES = 256;
    int MAX_DIMENSION_ENTITIES = 2048;
    double MIN_SPEED = 0.25;
    double MAX_SPEED = 4;

    UUID id();

    TemporalScope scope();

    Mode mode();

    int availableTicks();

    default Profile profile() {
        return Profile.MOTION;
    }

    default int skippedChanges() {
        return 0;
    }

    int rewind(int ticks, double speed);

    void pause();

    void resume();

    @Override
    void close();

    enum Mode {RECORDING, REWINDING, PAUSED, CLOSED}

    enum Profile {

        MOTION,

        WORLD
    }
}
