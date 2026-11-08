package org.academy.api.server.damage;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.LivingEvent;

/** Non-cancellable, once-per-hit intended damage after the ordinary writer has had its opportunity. */
public final class LivingDamageIntentEvent extends LivingEvent {
    private final DamageSource source;
    private final float beforeHealth, beforeAbsorption, damage;
    private final boolean bypassAbsorption;
    private boolean projectionApplied;

    public LivingDamageIntentEvent(LivingEntity subject, DamageSource source, float beforeHealth,
                                   float beforeAbsorption, float damage, boolean bypassAbsorption) {
        super(subject);
        this.source = source;
        this.beforeHealth = beforeHealth;
        this.beforeAbsorption = beforeAbsorption;
        this.damage = damage;
        this.bypassAbsorption = bypassAbsorption;
    }
    public DamageSource source() { return source; }
    public float beforeHealth() { return beforeHealth; }
    public float beforeAbsorption() { return beforeAbsorption; }
    public float damage() { return damage; }
    public boolean bypassAbsorption() { return bypassAbsorption; }
    /** Monotonic acknowledgement from a projection provider; never cancels or alters the intent. */
    public void markProjectionApplied() { projectionApplied = true; }
    public boolean projectionApplied() { return projectionApplied; }
}
