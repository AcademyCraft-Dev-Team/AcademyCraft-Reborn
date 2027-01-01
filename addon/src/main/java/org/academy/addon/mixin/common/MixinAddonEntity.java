package org.academy.addon.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.addon.common.mentalout.control.ImpressionRidingManager;
import org.academy.addon.common.mentalout.control.MentalControlRuntime;
import org.academy.api.common.entitycontrol.AttackDecision;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Entity.class, priority = 1100)
public abstract class MixinAddonEntity {
    @ModifyExpressionValue(
            method = "startRiding(Lnet/minecraft/world/entity/Entity;ZZ)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/EntityType;canSerialize()Z"
            )
    )
    private boolean academy$allowImpressionControlledPlayerVehicle(
            boolean serializable,
            Entity vehicle,
            boolean ignoredForce,
            boolean ignoredEmitGameEvent
    ) {
        return serializable || ImpressionRidingManager.permitsNonSerializableVehicle(
                Entity.class.cast(this),
                vehicle
        );
    }

    @Inject(
            method = "isAlliedTo(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$overrideMentalControlAlliance(
            Entity other,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(Entity.class.cast(this) instanceof LivingEntity source) || !(other instanceof LivingEntity target))
            return;
        var decision = MentalControlRuntime.allianceDecision(source, target);
        var reverseDecision = MentalControlRuntime.allianceDecision(target, source);
        if (decision == AttackDecision.ALLOW || reverseDecision == AttackDecision.ALLOW) {
            cir.setReturnValue(false);
        } else if (decision == AttackDecision.DENY || reverseDecision == AttackDecision.DENY) {
            cir.setReturnValue(true);
            cir.setReturnValue(true);
        }
    }
}
