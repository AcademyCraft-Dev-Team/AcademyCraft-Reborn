package org.academy.mixin.common;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.UUID;

@Mixin(EntityLookup.class)
public interface ExecutionEntityLookupAccess {
    @Accessor("byId") Int2ObjectMap<Entity> academy$executionById();
    @Accessor("byUuid") Map<UUID, Entity> academy$executionByUuid();
}
