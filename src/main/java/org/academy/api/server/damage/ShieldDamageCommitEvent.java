package org.academy.api.server.damage;

import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityEvent;
import org.academy.api.server.entity.ShieldSuppressionService;

/** Non-cancellable receipt for actual shield storage lost during an attributed damage settlement. */
public final class ShieldDamageCommitEvent extends EntityEvent {
    private final DamageSource source;
    private final Identifier pool;
    private final float before;
    private final float remaining;

    public ShieldDamageCommitEvent(Entity subject, DamageSource source, float before, float remaining) {
        this(subject, source, ShieldSuppressionService.ABSORPTION, before, remaining);
    }
    public ShieldDamageCommitEvent(Entity subject, DamageSource source, Identifier pool, float before, float remaining) {
        super(subject);
        this.source = source; this.pool = pool; this.before = before; this.remaining = remaining;
    }
    public DamageSource source() { return source; }
    public Identifier pool() { return pool; }
    public float before() { return before; }
    public float remaining() { return remaining; }
}
