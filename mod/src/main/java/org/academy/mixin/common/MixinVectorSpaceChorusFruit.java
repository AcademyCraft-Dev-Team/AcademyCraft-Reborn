package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ChorusFruitItem;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChorusFruitItem.class)
public abstract class MixinVectorSpaceChorusFruit {
    @WrapOperation(method = "finishUsingItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;randomTeleport(DDDZ)Z"))
    private boolean academy$observeChorusTeleport(LivingEntity subject, double x, double y, double z,
                                                  boolean particles, Operation<Boolean> original) {
        var level = subject.level();
        var from = subject.position();
        var success = original.call(subject, x, y, z, particles);
        if (success) VectorSpaceRuntime.completed(subject, level, from, "chorus", null);
        return success;
    }
}
