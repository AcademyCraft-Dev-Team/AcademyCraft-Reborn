package org.academy.internal.common.ability.program;

import java.util.Objects;
import java.util.UUID;

public final class ProgramOrientationHandoff {
    public static final int WINDOW_TICKS = 20;

    private final UUID controlId;
    private long until = Long.MIN_VALUE;

    public ProgramOrientationHandoff(UUID controlId) {
        this.controlId = Objects.requireNonNull(controlId, "controlId");
    }

    public boolean retain(long gameTime, UUID token, boolean programControl,
                          boolean exactLeaseActive, boolean angularOperationActive) {
        if (!controlId.equals(token) || !programControl || !exactLeaseActive) {
            until = Long.MIN_VALUE;
            return false;
        }
        if (angularOperationActive) {
            until = gameTime > Long.MAX_VALUE - WINDOW_TICKS ? Long.MAX_VALUE : gameTime + WINDOW_TICKS;
            return true;
        }
        return until != Long.MIN_VALUE && gameTime <= until;
    }
}
