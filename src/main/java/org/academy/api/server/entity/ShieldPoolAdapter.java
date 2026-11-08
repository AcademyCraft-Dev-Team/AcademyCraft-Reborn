package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;

/**
 * Explicit integration for a third-party shield pool. Reads must access its actual storage, not
 * damage declarations or this service's projection. All callbacks run on the server thread.
 * Resource-payment defenses (CP, durability, canceled hits) are not shield pools.
 */
public interface ShieldPoolAdapter {
    Identifier id();
    boolean supports(Entity subject);
    default Entity canonicalSubject(Entity subject) { return subject; }
    float current(Entity subject);
    void writeCurrent(Entity subject, float amount);

    /** Install the pool's read/write/maximum ceiling; positive infinity removes only this limit. */
    void setCeiling(Entity subject, float ceiling);
}
