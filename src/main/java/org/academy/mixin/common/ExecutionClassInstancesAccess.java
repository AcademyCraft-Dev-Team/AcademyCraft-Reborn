package org.academy.mixin.common;

import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

@Mixin(ClassInstanceMultiMap.class)
public interface ExecutionClassInstancesAccess {
    @Accessor("allInstances") List<Entity> academy$executionAllInstances();
    @Accessor("byClass") Map<Class<?>, List<Entity>> academy$executionByClass();
}
