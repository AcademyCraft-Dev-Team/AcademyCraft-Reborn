package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.player.Player;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Player stores absorption in synced data instead of LivingEntity's backing field. */
@Mixin(Player.class)
public abstract class MixinPlayerShieldSuppression {
    @ModifyReturnValue(method = "getAbsorptionAmount", at = @At("RETURN"))
    private float academy$projectShield(float observed) {
        float projected = ShieldSuppressionService.projectedAbsorption(Player.class.cast(this), observed);
        return Float.isFinite(projected) ? projected : observed;
    }

    @WrapMethod(method = "internalSetAbsorptionAmount")
    private void academy$commitShield(float requested, Operation<Void> original) {
        ShieldSuppressionService.writeAbsorption(Player.class.cast(this), requested,
                amount -> original.call((float) amount));
    }
}
