package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

/** A verified combat-health storage route. Resource accounts and shield pools are not health. */
public interface CombatHealthAdapter {
    Identifier id();
    boolean supports(LivingEntity subject);
    /** Reads actual accepted storage, bypassing projected getter values. */
    float current(LivingEntity subject);
    /** Returns true only if the requested value was accepted by the actual storage. */
    boolean writeCurrent(LivingEntity subject, float value);
}
