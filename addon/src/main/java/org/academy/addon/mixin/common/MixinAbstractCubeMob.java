package org.academy.addon.mixin.common;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import org.academy.api.common.entitycontrol.AttackDecision;
import org.academy.addon.common.mentalout.control.MentalControlRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Slime.class)
public abstract class MixinAbstractCubeMob {

    @Shadow
    protected abstract boolean isDealsDamage();

    @Shadow
    protected abstract void dealDamage(LivingEntity target);

    @Inject(method = "push", at = @At("TAIL"))
    private void academy$damageAuthorizedMentalControlTarget(Entity entity, CallbackInfo ignoredCi) {
        if (!isDealsDamage() || !(entity instanceof LivingEntity target)
                || entity instanceof Player || entity instanceof IronGolem) return;
        var cubeMob = Slime.class.cast(this);
        if (MentalControlRuntime.attackDecision(cubeMob, target) == AttackDecision.ALLOW) {
            dealDamage(target);
        }
    }
}
