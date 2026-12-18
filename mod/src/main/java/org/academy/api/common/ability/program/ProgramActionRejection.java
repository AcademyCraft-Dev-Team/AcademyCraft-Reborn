package org.academy.api.common.ability.program;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class ProgramActionRejection extends RuntimeException {
    private final Reason reason;

    public ProgramActionRejection(Reason reason) {
        this(reason, null);
    }

    public ProgramActionRejection(Reason reason, @Nullable Throwable cause) {
        super(Objects.requireNonNull(reason, "reason").name(), cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {
        PREPARING,
        STALE_BINDING,
        CONFLICTING_INPUTS,
        INVALID_INPUT,
        TARGET_UNREACHABLE,
        ACTION_BUSY,
        NATIVE_CAST_REJECTED,
        UNAVAILABLE,
        INSUFFICIENT_CP
    }
}
