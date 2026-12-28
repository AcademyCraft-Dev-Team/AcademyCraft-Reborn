package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class MixinShieldSuppression {
    @ModifyReturnValue(method = {"getAbsorptionAmount", "getMaxAbsorption"}, at = @At("RETURN"))
    private float academy$projectShield(float observed) {
        float projected = ShieldSuppressionService.projectedAbsorption(LivingEntity.class.cast(this), observed);
        return Float.isFinite(projected) ? projected : observed;
    }

    @WrapMethod(method = {"setAbsorptionAmount", "internalSetAbsorptionAmount"})
    private void academy$commitShield(float requested, Operation<Void> original) {
        ShieldSuppressionService.writeAbsorption(LivingEntity.class.cast(this), requested,
                amount -> original.call((float) amount));
    }
}
