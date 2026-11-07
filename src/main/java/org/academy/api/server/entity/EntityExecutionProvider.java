package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

import java.util.Optional;

/** Optional integration for a known external survival controller or instrumentation backend. */
public interface EntityExecutionProvider {
    Identifier id();

    /** Stable identity of a controller which can recreate this target with a different UUID. */
    default Optional<String> controllerId(LivingEntity target) {
        return Optional.empty();
    }

    /** Register an instance-bound scope. Irreversible changes belong in commit. */
    default void authorize(EntityExecutionContext context) {
    }

    EntityExecutionProviderResult commit(EntityExecutionContext context);

    default EntityExecutionProviderResult inspect(EntityExecutionContext context) {
        return new EntityExecutionProviderResult(true, "Provider has not supplied survival-reference inspection");
    }

    default void release(EntityExecutionContext context) {
    }
}
