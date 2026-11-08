package org.academy.api.server.damage;

import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityEvent;

/** Non-cancellable, verified pool-specific damage intent; listeners must authorize any forced projection. */
public final class ShieldDamageIntentEvent extends EntityEvent {
    private final Identifier pool;
    private final DamageSource source;
    private final float before;
    private final float damage;

    public ShieldDamageIntentEvent(Entity subject, Identifier pool, DamageSource source, float before, float damage) {
        super(subject);
        this.pool = pool; this.source = source; this.before = before; this.damage = damage;
    }
    public Identifier pool() { return pool; }
    public DamageSource source() { return source; }
    public float before() { return before; }
    public float damage() { return damage; }
}
