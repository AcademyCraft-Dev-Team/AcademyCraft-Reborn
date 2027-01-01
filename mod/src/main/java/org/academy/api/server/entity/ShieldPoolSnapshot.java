package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;

public record ShieldPoolSnapshot(Entity subject, Identifier pool, float amount) {
}
