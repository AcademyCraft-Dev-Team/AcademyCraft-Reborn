package org.academy.mixin.common;

import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ExperienceOrb.class)
public interface TemporalOrbAccess {
    @Accessor("count")
    int academy$orbCount();
}
