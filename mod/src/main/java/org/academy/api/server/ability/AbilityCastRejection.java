package org.academy.api.server.ability;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class AbilityCastRejection extends RuntimeException {
    private final AbilityCastResult result;

    public AbilityCastRejection(AbilityCastResult result) {
        this(result, null);
    }

    public AbilityCastRejection(AbilityCastResult result, @Nullable Throwable cause) {
        super(Objects.requireNonNull(result).name(), cause);
        if (result == AbilityCastResult.ACCEPTED) {
            throw new IllegalArgumentException("Acceptance is not a cast rejection");
        }
        this.result = result;
    }

    public AbilityCastResult result() {
        return result;
    }
}
