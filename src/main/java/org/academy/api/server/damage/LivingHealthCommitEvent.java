package org.academy.api.server.damage;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.LivingEvent;

/** Non-cancellable receipt after a damage writer accepts health loss, including resource protection. */
public final class LivingHealthCommitEvent extends LivingEvent {
    private final DamageSource source;
    private final float before;
    private final float health;

    public LivingHealthCommitEvent(LivingEntity subject, DamageSource source, float before, float health) {
        super(subject);
        this.source = source;
        this.before = before;
        this.health = health;
    }

    public DamageSource source() { return source; }
    public float before() { return before; }
    public float health() { return health; }
}
