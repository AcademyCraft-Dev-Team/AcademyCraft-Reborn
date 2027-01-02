package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Direction.class)
abstract class MixinSubLevelDirection {
    @ModifyExpressionValue(method = {"orderedByNearest", "getFacingAxis"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
    private static float academy$localPitch(float original, Entity entity) {
        return SubLevelInteractionSpace.pitch(entity, original);
    }

    @ModifyExpressionValue(method = {"orderedByNearest", "getFacingAxis"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
    private static float academy$localYaw(float original, Entity entity) {
        return SubLevelInteractionSpace.yaw(entity, original);
    }
}
