package org.academy.mixin.common;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntity.class)
public interface LivingAbsorptionAccessor {
    @Accessor("absorptionAmount") float academy$storedAbsorption();
}
