package org.academy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.academy.internal.client.animation.ArticulatedPartAccess;
import org.academy.internal.client.animation.JointBendField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
public abstract class MixinPlayerModel {

    @Inject(
            method = "translateToHand(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At("RETURN")
    )
    private void academy$applyCurvedWristToHand(
            AvatarRenderState ignoredState,
            HumanoidArm arm,
            PoseStack poseStack,
            CallbackInfo ignoredCi
    ) {
        var model = PlayerModel.class.cast(this);
        var armPart = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        if ((Object) armPart instanceof ArticulatedPartAccess access) {
            JointBendField field = access.academy$getBendField();
            if (field != null && field.isActive() && field.mode() == JointBendField.Mode.ARM) {

                float twistPivotX = arm == HumanoidArm.RIGHT ? -1.0f : 1.0f;
                poseStack.mulPose(field.computeWristDeltaMatrix(JointBendField.ARM_MAX_Y, twistPivotX));
            }
        }
    }
}
