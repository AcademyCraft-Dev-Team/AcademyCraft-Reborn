package org.academy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.academy.internal.client.render.entitycut.CutVertexCapture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.github.L_Ender.lionfishapi.client.model.tools.AdvancedModelBox", remap = false)
public abstract class MixinLionfishCubeCutCapture {
    @Inject(method = "doRender", at = @At(value = "FIELD",
            target = "Lcom/github/L_Ender/lionfishapi/client/model/tools/LionfishModelRenderUtils$ModelBox;quads:[Lcom/github/L_Ender/lionfishapi/client/model/tools/LionfishModelRenderUtils$TexturedQuad;"),
            require = 0)
    private void academy$beginCutComponent(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay,
                                           int color, CallbackInfo ci) {
        CutVertexCapture.beginComponent(consumer);
    }
}
