package org.academy.api.server.entity;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

public final class SimulatedLivingDeathEvent extends LivingDeathEvent {
    public SimulatedLivingDeathEvent(LivingEntity entity, DamageSource source) {
        super(entity, source);
    }

    @Override
    public void setCanceled(boolean canceled) {
        super.setCanceled(false);
    }
}
