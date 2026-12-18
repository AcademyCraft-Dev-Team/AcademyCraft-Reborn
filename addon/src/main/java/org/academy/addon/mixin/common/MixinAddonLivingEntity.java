package org.academy.addon.mixin.common;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.entitycontrol.AttackDecision;
import org.academy.api.common.entitycontrol.MentalPerceptionApi;
import org.academy.addon.common.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.world.damagesource.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LivingEntity.class, priority = 1100)
public abstract class MixinAddonLivingEntity {
    @Inject(
            method = "hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$checkControlledDamage(
            ServerLevel level,
            DamageSource source,
            float damage,
            CallbackInfoReturnable<Boolean> cir
    ) {
        var victim = (LivingEntity) (Object) this;
        if (!TrueDamageCompatibility.isHurtProbe(victim, source)
                && source.getEntity() instanceof LivingEntity attacker
                && attacker != victim
                && MentalControlRuntime.damageDecision(attacker, victim) == AttackDecision.DENY) {
            cir.setReturnValue(false);
            return;
        }
    }

    @Inject(
            method = "hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$filterMentalPerceptionLineOfSight(
            Entity target,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (target instanceof LivingEntity living
                && !MentalPerceptionApi.canPerceive((LivingEntity) (Object) this, living)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canAttack", at = @At("HEAD"), cancellable = true)
    private void academy$allowMentalControlTarget(
            LivingEntity target,
            CallbackInfoReturnable<Boolean> cir
    ) {
        var decision = MentalControlRuntime.attackDecision((LivingEntity) (Object) this, target);
        if (decision == AttackDecision.ALLOW) cir.setReturnValue(true);
        if (decision == AttackDecision.DENY) cir.setReturnValue(false);
    }

    @Inject(method = "travelRidden", at = @At("HEAD"), cancellable = true)
    private void academy$blockRiderInputDuringMentalStupor(
            Player controller,
            Vec3 selfInput,
            CallbackInfo ci
    ) {
        if ((Object) this instanceof Mob mob && MentalControlRuntime.isFrozen(mob)) {
            mob.travel(Vec3.ZERO);
            ci.cancel();
        }
    }
}
