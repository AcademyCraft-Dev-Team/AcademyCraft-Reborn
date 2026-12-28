package org.academy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.academy.internal.client.render.entitycut.CutVertexCapture;
import org.academy.internal.client.render.erosion.ErodedZombieModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelPart.Cube.class)
public abstract class MixinModelCubeCutCapture {
    @Inject(method = "compile", at = @At("HEAD"), cancellable = true)
    private void academy$beginCutComponent(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay,
                                           int color, CallbackInfo ci) {
        CutVertexCapture.beginComponent(consumer);
        if (ErodedZombieModel.replace(ModelPart.Cube.class.cast(this),
                pose, consumer, light, overlay, color)) ci.cancel();
    }
}
