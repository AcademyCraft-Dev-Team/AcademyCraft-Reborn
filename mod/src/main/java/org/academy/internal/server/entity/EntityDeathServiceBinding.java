package org.academy.internal.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.EntityDeathService;

public final class EntityDeathServiceBinding implements EntityDeathService.Provider {
    @Override
    public boolean completeLethalDamage(ServerLevel level, LivingEntity target, DamageSource source) {
        return EntityDeathRuntime.complete(level, target, source);
    }
}
