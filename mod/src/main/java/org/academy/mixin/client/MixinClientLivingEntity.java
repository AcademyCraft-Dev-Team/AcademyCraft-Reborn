package org.academy.mixin.client;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.client.ability.VectorReflectionClientRuntime;
import org.academy.internal.client.animation.YsmAnimationClient;
import org.academy.internal.common.world.effect.StatusEffects;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class MixinClientLivingEntity {
    @Inject(
            method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$protectVectorReflectionEffect(
            MobEffectInstance effect,
            Entity ignoredSource,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.shouldReflectEffect(player, effect)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canBeAffected", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionEffectApplicability(
            MobEffectInstance effect,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.shouldReflectEffect(player, effect)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
            method = "forceAddEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$protectVectorReflectionForcedEffect(
            MobEffectInstance effect,
            Entity ignoredSource,
            CallbackInfo ci
    ) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.shouldReflectEffect(player, effect)) {
            ci.cancel();
        }
    }

    @Inject(method = "hasEffect", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionHasEffect(
            Holder<MobEffect> effect,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!cir.getReturnValue() || !(LivingEntity.class.cast(this) instanceof LocalPlayer player)) return;
        if (VectorReflectionClientRuntime.shouldReflectEffect(player, new MobEffectInstance(effect))) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "getEffect", at = @At("RETURN"), cancellable = true)
    private void academy$resolveClientEffect(
            Holder<MobEffect> effect,
            CallbackInfoReturnable<@Nullable MobEffectInstance> cir
    ) {
        if (LivingEntity.class.cast(this) instanceof AbstractClientPlayer player
                && effect.isBound() && effect.value() instanceof StatusEffects.AnimationSignal) {
            cir.setReturnValue(YsmAnimationClient.sample(player, effect));
            return;
        }
        var instance = cir.getReturnValue();
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.shouldReflectEffect(player, instance)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "isDeadOrDying", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionDying(CallbackInfoReturnable<Boolean> cir) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isAlive", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionAlive(CallbackInfoReturnable<Boolean> cir) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionRemoval(Entity.RemovalReason reason, CallbackInfo ci) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)
                && reason != Entity.RemovalReason.CHANGED_DIMENSION
                && reason != Entity.RemovalReason.UNLOADED_WITH_PLAYER) {
            VectorReflectionClientRuntime.sanitize(player);
            ci.cancel();
        }
    }

    @Inject(method = "kill", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionKill(CallbackInfo ci) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)) {
            VectorReflectionClientRuntime.sanitize(player);
            ci.cancel();
        }
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionDeath(DamageSource ignoredSource, CallbackInfo ci) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)) {
            VectorReflectionClientRuntime.sanitize(player);
            ci.cancel();
        }
    }

    @Inject(method = "knockback", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionKnockback(
            double ignoredPower,
            double ignoredX,
            double ignoredZ,
            CallbackInfo ci
    ) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)) {
            ci.cancel();
        }
    }

    @Inject(method = "animateHurt", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorHurtAnimation(float ignoredDirection, CallbackInfo ci) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)) {
            VectorReflectionClientRuntime.sanitize(player);
            ci.cancel();
        }
    }

    @Inject(method = "handleDamageEvent", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorDamageEvent(DamageSource ignoredSource, CallbackInfo ci) {
        if (LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)) {
            VectorReflectionClientRuntime.sanitize(player);
            ci.cancel();
        }
    }

    @Inject(method = "handleEntityEvent", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorDamageState(byte state, CallbackInfo ci) {
        if ((state == 2 || state == 3)
                && LivingEntity.class.cast(this) instanceof LocalPlayer player
                && VectorReflectionClientRuntime.isProtected(player)) {
            VectorReflectionClientRuntime.sanitize(player);
            ci.cancel();
        }
    }
}
