package org.academy.api.server.ability.spell;

import java.util.Objects;

public final class SpellGeometryException extends IllegalArgumentException {
    private final Reason reason;

    public SpellGeometryException(Reason reason, String message) {
        super(message);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {INVALID_INPUT, CONFLICTING_INPUTS, TARGET_UNREACHABLE, UNAVAILABLE}
}
