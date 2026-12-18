package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;

import java.util.UUID;

public interface AbilitySync {
    boolean schedulePlayerSync(UUID uuid, Identifier syncType);
}
