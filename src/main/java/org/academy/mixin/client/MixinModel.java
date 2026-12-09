package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import org.academy.internal.client.animation.ArticulatedRenderScope;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Gates {@link ArticulatedRenderScope} strictly to {@link HumanoidModel} render passes
 * (player avatar and armor) so vanilla first-person {@code Model.Simple} hands, maps,
 * and carry passes NEVER inherit a stale third-person bend field.
 */
@Mixin(Model.class)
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
