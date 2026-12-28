package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.ValueInput;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Authorizes the exact final vanilla health submission, after mutable damage/heal events. */
@Mixin(LivingEntity.class)
public abstract class MixinMisakaVitalWrites {
    @WrapOperation(method = "actuallyHurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;setHealth(F)V"))
    private void academy$misakaDamage(LivingEntity entity, float requested, Operation<Void> original,
                                      ServerLevel ignoredLevel, DamageSource source, float ignoredAmount) {
        MisakaVitalState.vanillaWrite(entity, requested, source, "damage", value -> {
            original.call(entity, (float) value);
            return true;
        });
    }

    @WrapOperation(method = "heal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;setHealth(F)V"))
    private void academy$misakaHeal(LivingEntity entity, float requested, Operation<Void> original) {
        MisakaVitalState.vanillaWrite(entity, requested, null, "heal", value -> {
            original.call(entity, (float) value);
            return true;
        });
    }

    @WrapOperation(method = "readAdditionalSaveData", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;setHealth(F)V"))
    private void academy$misakaLoad(LivingEntity entity, float requested, Operation<Void> original, ValueInput ignoredInput) {
        MisakaVitalState.vanillaWrite(entity, requested, null, "load", value -> {
            original.call(entity, (float) value);
            return true;
        });
    }
}
