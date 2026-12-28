package org.academy.mixin.client;

import com.geckolib.cache.model.cuboid.GeoCube;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.academy.internal.client.render.entitycut.CutVertexCapture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GeoCube.class, remap = false)
public abstract class MixinGeoCubeCutCapture {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V",
            require = 0, at = @At("HEAD"))
    private void academy$beginCutComponent(PoseStack ignoredPose, VertexConsumer consumer, int ignoredLight, int ignoredOverlay,
                                           int ignoredColor, CallbackInfo ignoredCi) {
        CutVertexCapture.beginComponent(consumer);
    }
}
