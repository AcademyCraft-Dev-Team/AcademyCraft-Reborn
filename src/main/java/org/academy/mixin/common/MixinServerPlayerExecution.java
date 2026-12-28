package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.internal.server.entity.EntityDeathRuntime;
import org.academy.internal.common.ability.accelerator.reflection.VectorReflectionRuntime;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthSnapshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class MixinServerPlayerExecution {
    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void academy$observeExecutionDeath(DamageSource ignoredSource, CallbackInfo ci) {
        var player = ServerPlayer.class.cast(this);
        if (VectorReflectionRuntime.preventDeath(player)) {
            ci.cancel();
            return;
        }
        if (!EntityExecutionService.tryBeginDeathProcedure(player)) {
            ci.cancel();
        }
    }

    @Inject(method = "die", at = @At(value = "NEW", target = "net/minecraft/network/protocol/game/ClientboundPlayerCombatKillPacket"))
    private void academy$endVectorMirror(DamageSource ignoredSource, CallbackInfo ignoredCi) {
        VectorHealthSnapshot.endForDeath(ServerPlayer.class.cast(this));
    }

    @Inject(method = "die", at = @At("TAIL"))
    private void academy$confirmPlayerCutDeath(DamageSource ignoredSource, CallbackInfo ignoredCi) {
        EntityDeathRuntime.onVanillaDeathCompleted(ServerPlayer.class.cast(this));
    }

    @WrapOperation(method = "die", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CommonHooks;onLivingDeath(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;)Z"))
    private boolean academy$commitAuthorizedPlayerDeath(LivingEntity target, DamageSource source,
                                                        Operation<Boolean> original) {
        EntityExecutionService.onDeathEvent(target);
        if (EntityDeathRuntime.deferDeathNotification(target)
                || HealthDamageObservations.deferDeathNotification(target, source)) return false;
        boolean cancelled = original.call(target, source);
        EntityDeathRuntime.onVanillaDeathEvent(target, cancelled);
        return cancelled;
    }
}
