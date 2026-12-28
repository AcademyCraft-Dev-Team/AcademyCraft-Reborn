package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import org.academy.internal.common.ability.electromaster.arc.VanillaLightningEffects.ColdBolt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LightningBolt.class)
public abstract class MixinLightningBolt {
    @Inject(method = "spawnFire", at = @At("HEAD"), cancellable = true)
    private void academy$skipIgnition(int ignoredAdditionalSources, CallbackInfo ci) {
        if ((Object) this instanceof ColdBolt) ci.cancel();
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V"))
    private void academy$preserveFireTime(Entity target, ServerLevel level, LightningBolt bolt, Operation<Void> original) {
        int fireTicks = target.getRemainingFireTicks();
        original.call(target, level, bolt);
        if (bolt instanceof ColdBolt && target.getRemainingFireTicks() > fireTicks) {
            target.setRemainingFireTicks(fireTicks);
        }
    }
}
