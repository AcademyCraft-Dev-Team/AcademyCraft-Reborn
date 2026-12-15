package org.academy.mixin.common;

import net.minecraft.world.effect.MobEffectInstance;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MobEffectInstance.class)
public interface TemporalHiddenEffectAccess {
    @Accessor("hiddenEffect")
    @Nullable MobEffectInstance academy$hiddenEffect();
}
