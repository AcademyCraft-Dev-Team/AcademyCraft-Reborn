package org.academy.mixin.client;

import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.cache.object.GeoCube;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.academy.internal.client.render.entitycut.CutVertexCapture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GeoRenderer.class, remap = false)
public interface MixinGeoCubeCutCapture {
    @Inject(method = "renderCube", at = @At("HEAD"))
    private void academy$beginCutComponent(PoseStack pose, GeoCube cube, VertexConsumer consumer, int light, int overlay,
                                           int color, CallbackInfo ci) {
        CutVertexCapture.beginComponent(consumer);
    }
}
