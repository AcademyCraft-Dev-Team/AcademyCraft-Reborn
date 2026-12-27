package org.academy.api.server.damage;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityEvent;

public final class ShieldDamageIntentEvent extends EntityEvent {
    private final ResourceLocation pool;
    private final DamageSource source;
    private final float before;
    private final float damage;

    public ShieldDamageIntentEvent(Entity subject, ResourceLocation pool, DamageSource source, float before, float damage) {
        super(subject);
        this.pool = pool; this.source = source; this.before = before; this.damage = damage;
    }
    public ResourceLocation pool() { return pool; }
    public DamageSource source() { return source; }
    public float before() { return before; }
    public float damage() { return damage; }
}
