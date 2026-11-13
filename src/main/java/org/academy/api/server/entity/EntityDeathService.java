package org.academy.api.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.server.entity.EntityDeathRuntime;

/** Shared settlement for an already authorized lethal health submission, on its server thread. */
public final class EntityDeathService {
    private EntityDeathService() {}

    /** Offers the target its normal death callback, then completes any evaded vanilla effects. */
    public static boolean completeLethalDamage(ServerLevel level, LivingEntity target, DamageSource source) {
        return EntityDeathRuntime.complete(level, target, source);
    }
}
