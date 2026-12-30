package org.academy.mixin.common;

import org.academy.api.common.entitycontrol.MobGoalAccess;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.teleport.effect.NeedleDamage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
public abstract class MixinMob implements MobGoalAccess {
    @Inject(method = "doHurtTarget", at = @At("HEAD"), cancellable = true)
    private void academy$blockElectricalAttack(ServerLevel ignoredLevel, Entity ignoredTarget,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (AbilityCategories.ELECTROMASTER.get().blocksMobAttack(Mob.class.cast(this))
                || NeedleDamage.isPinned(Mob.class.cast(this))) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void academy$blockInterruptedAi(CallbackInfo ci) {
        var mob = Mob.class.cast(this);
        if (AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(mob) <= 0
                && !NeedleDamage.isPinned(mob)) return;
        var verticalVelocity = Math.min(0.0, mob.getDeltaMovement().y);
        mob.stopInPlace();
        mob.setJumping(false);
        mob.setDeltaMovement(0.0, verticalVelocity, 0.0);
        ci.cancel();
    }

    @Shadow
    protected GoalSelector goalSelector;
    @Shadow
    protected GoalSelector targetSelector;

    @Override
    public void academy$stopAutonomousGoals() {
        goalSelector.getAvailableGoals().forEach(goal -> {
            if (goal.isRunning()) goal.stop();
        });
        targetSelector.getAvailableGoals().forEach(goal -> {
            if (goal.isRunning()) goal.stop();
        });
    }
}
