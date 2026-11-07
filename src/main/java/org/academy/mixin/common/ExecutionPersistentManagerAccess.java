package org.academy.mixin.common;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Set;
import java.util.UUID;

@Mixin(PersistentEntitySectionManager.class)
public interface ExecutionPersistentManagerAccess {
    @Accessor("visibleEntityStorage") EntityLookup<Entity> academy$executionLookup();
    @Accessor("knownUuids") Set<UUID> academy$executionKnownUuids();
}
