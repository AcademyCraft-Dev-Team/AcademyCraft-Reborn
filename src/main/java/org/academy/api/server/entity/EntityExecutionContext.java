package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

/** Immutable authorization bound to one target instance and one server generation. */
public record EntityExecutionContext(UUID executionId, LivingEntity actor, LivingEntity target,
                                     DamageSource source, Identifier reason, long generation) {
}
