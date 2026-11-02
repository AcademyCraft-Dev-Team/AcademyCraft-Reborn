package org.academy.mixin.common;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Entity.class)
public interface MisakaEntityLifecycleAccess {
    @Accessor("levelCallback")
    EntityInLevelCallback academy$getLifecycleCallback();

    @Accessor("levelCallback")
    void academy$setLifecycleCallback(EntityInLevelCallback callback);
}
