package org.academy.mixin.common;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EntityTickList.class)
public interface ExecutionEntityTickListAccess {
    @Accessor("active") Int2ObjectMap<Entity> academy$executionActive();
    @Accessor("passive") Int2ObjectMap<Entity> academy$executionPassive();
    @Accessor("iterated") @Nullable Int2ObjectMap<Entity> academy$executionIterated();
    @Invoker("ensureActiveIsNotIterated") void academy$executionEnsureMutable();
}
