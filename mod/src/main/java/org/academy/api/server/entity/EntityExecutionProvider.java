package org.academy.api.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

import java.util.Optional;

public interface EntityExecutionProvider {
    ResourceLocation id();

    default Optional<String> controllerId(LivingEntity target) {
        return Optional.empty();
    }

    default void authorize(EntityExecutionContext context) {
    }

    EntityExecutionProviderResult commit(EntityExecutionContext context);

    default EntityExecutionProviderResult inspect(EntityExecutionContext context) {
        return new EntityExecutionProviderResult(true, "Provider has not supplied survival-reference inspection");
    }

    default void release(EntityExecutionContext context) {
    }
}
