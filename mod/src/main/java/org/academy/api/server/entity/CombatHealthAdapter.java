package org.academy.api.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

public interface CombatHealthAdapter {
    ResourceLocation id();
    boolean supports(LivingEntity subject);

    float current(LivingEntity subject);

    boolean writeCurrent(LivingEntity subject, float value);
}
