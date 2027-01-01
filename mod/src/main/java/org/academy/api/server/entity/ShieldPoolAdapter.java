package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;

public interface ShieldPoolAdapter {
    Identifier id();

    boolean supports(Entity subject);

    default Entity canonicalSubject(Entity subject) {
        return subject;
    }

    float current(Entity subject);

    void writeCurrent(Entity subject, float amount);

    void setCeiling(Entity subject, float ceiling);
}
