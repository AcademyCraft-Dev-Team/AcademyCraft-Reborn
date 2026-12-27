package org.academy.api.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

public record EntityExecutionContext(UUID executionId, LivingEntity actor, LivingEntity target,
                                     DamageSource source, ResourceLocation reason, long generation) {
}
