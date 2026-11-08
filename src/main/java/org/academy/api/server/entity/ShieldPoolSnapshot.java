package org.academy.api.server.entity;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;

/** One verified, canonical shield pool's current effective amount; never inferred from CP or damage declarations. */
public record ShieldPoolSnapshot(Entity subject, Identifier pool, float amount) {}
