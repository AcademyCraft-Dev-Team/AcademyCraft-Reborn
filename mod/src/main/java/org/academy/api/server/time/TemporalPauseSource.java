package org.academy.api.server.time;

public enum TemporalPauseSource {
    VANILLA_FREEZE,
    ACADEMY_PAUSE,
    EXTERNAL_COMPATIBILITY,
    CONTROL_TERMINAL_DIMENSION;

    public TemporalPauseSource immunityFamily() {
        return this == CONTROL_TERMINAL_DIMENSION ? ACADEMY_PAUSE : this;
    }
}
