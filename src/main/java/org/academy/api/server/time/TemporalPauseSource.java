package org.academy.api.server.time;

/** Sources of a hard time pause that may be bypassed independently. */
public enum TemporalPauseSource {
    VANILLA_FREEZE,
    ACADEMY_PAUSE,
    EXTERNAL_COMPATIBILITY,
    CONTROL_TERMINAL_DIMENSION;

    /** A terminal field is Academy time control with an additional item-specific exemption. */
    public TemporalPauseSource immunityFamily() {
        return this == CONTROL_TERMINAL_DIMENSION ? ACADEMY_PAUSE : this;
    }
}
