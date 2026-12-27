package org.academy.api.server.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

public record ShieldPoolSnapshot(Entity subject, ResourceLocation pool, float amount) {}
