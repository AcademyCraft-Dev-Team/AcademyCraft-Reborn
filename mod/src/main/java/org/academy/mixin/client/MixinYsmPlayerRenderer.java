package org.academy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.academy.internal.client.animation.YsmPlayerPose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.OoooOoo0o0000O0o00o0O0Oo", remap = false)
abstract class MixinYsmPlayerRenderer {
    @ModifyVariable(method = "oOo0OO0O0o000OO0O000oo0o(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/elfmcys/yesstevemodel/O0OOo0OoOoo0o0o0oO000o00;[F[FIIIIFFFF)V",
            at = @At("HEAD"), ordinal = 0, argsOnly = true, require = 0)
    private static float[] academy$applyPlayerPose(float[] pose, VertexConsumer ignoredBuffer, PoseStack.Pose ignoredPose,
                                                   @Coerce Object model) {
        return YsmPlayerPose.apply(model, pose);
    }
}
