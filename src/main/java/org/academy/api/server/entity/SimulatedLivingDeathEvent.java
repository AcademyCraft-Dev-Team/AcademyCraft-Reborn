package org.academy.api.server.entity;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Notification of an irrevocable lethal settlement after the normal death callback was bypassed
 * or cancelled. Existing LivingDeathEvent listeners also receive this event. Loot events retain
 * their normal cancellation and gamerule semantics. Cancellation attempts cannot hide this
 * notification from subsequent listeners or prevent the settlement.
 */
public final class SimulatedLivingDeathEvent extends LivingDeathEvent {
    public SimulatedLivingDeathEvent(LivingEntity entity, DamageSource source) {
        super(entity, source);
    }

    @Override
    public void setCanceled(boolean canceled) {
        super.setCanceled(false);
    }
}
