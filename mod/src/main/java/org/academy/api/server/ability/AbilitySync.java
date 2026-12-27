package org.academy.api.server.ability;

import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

public interface AbilitySync {
    boolean schedulePlayerSync(UUID uuid, ResourceLocation syncType);
}
