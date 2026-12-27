package org.academy.api.common.ability.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.server.ability.program.PrecisionTarget;

import java.util.Optional;
import java.util.UUID;

public interface ProgramExecutionContext {
    long gameTime();

    int nodeId();

    default void submit(ProgramAction action) {
        throw new IllegalStateException("This context does not accept world actions");
    }

    ResourceLocation nodeType();

    default Optional<ProgramTargetResolver> targetResolver() {
        return Optional.empty();
    }

    default Optional<ProgramFactor> localProjection(ProgramFactor.Projection handle) {
        return Optional.empty();
    }

    default Optional<PrecisionTarget> precisionTarget(ProgramFactor factor) {
        return Optional.empty();
    }

    default Optional<UUID> launchedProjectile() {
        return Optional.empty();
    }
}
