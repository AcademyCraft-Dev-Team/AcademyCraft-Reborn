package org.academy.mixin.common;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface TemporalEffectAccess {
    @Invoker("updateEffectVisibility")
    void academy$markReplayedEffectsDirty();

    @Invoker("updateDirtyEffects")
    void academy$syncReplayedEffects();
}
