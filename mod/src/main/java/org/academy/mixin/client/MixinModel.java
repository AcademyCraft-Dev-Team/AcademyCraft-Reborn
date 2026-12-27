package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.AgeableListModel;
import org.academy.internal.client.animation.ArticulatedRenderScope;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(AgeableListModel.class)
public abstract class MixinModel {
    @WrapMethod(method = "renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V")
    private void academy$wrapHumanoidCurvedPass(
            PoseStack poseStack,
            VertexConsumer consumer,
            int packedLight,
            int packedOverlay,
            int color,
            Operation<Void> original
    ) {
        boolean isHumanoid = (Object) this instanceof HumanoidModel<?>;
        if (isHumanoid) {
            ArticulatedRenderScope.beginHumanoidPass();
        }
        try {
            original.call(poseStack, consumer, packedLight, packedOverlay, color);
        } finally {
            if (isHumanoid) {
                ArticulatedRenderScope.endHumanoidPass();
            }
        }
    }
}
