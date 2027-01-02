package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.ValueInput;
import org.academy.internal.common.world.entity.misaka.protection.MisakaProtectionRuntime;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class MixinMisakaVitalWrites {
    @Inject(method = "getHealth", at = @At("HEAD"), cancellable = true)
    private void academy$misakaHealth(CallbackInfoReturnable<Float> cir) {
        var subject = LivingEntity.class.cast(this);
        if (MisakaProtectionRuntime.fallback() && MisakaVitalState.protects(subject))
            cir.setReturnValue(MisakaProtectionRuntime.health(subject));
    }

    @Inject(method = "getMaxHealth", at = @At("HEAD"), cancellable = true)
    private void academy$misakaMaximum(CallbackInfoReturnable<Float> cir) {
        var subject = LivingEntity.class.cast(this);
        if (MisakaProtectionRuntime.fallback() && MisakaVitalState.protects(subject))
            cir.setReturnValue(MisakaProtectionRuntime.maximum(subject));
    }

    @Inject(method = "isDeadOrDying", at = @At("HEAD"), cancellable = true)
    private void academy$misakaDying(CallbackInfoReturnable<Boolean> cir) {
        if (MisakaProtectionRuntime.fallback() && MisakaProtectionRuntime.blocksDeath(LivingEntity.class.cast(this)))
            cir.setReturnValue(false);
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void academy$misakaDie(CallbackInfo ci) {
        if (MisakaProtectionRuntime.fallback() && MisakaProtectionRuntime.blocksDeath(LivingEntity.class.cast(this)))
            ci.cancel();
    }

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
