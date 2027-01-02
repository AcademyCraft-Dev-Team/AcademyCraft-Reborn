package org.academy.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.render.AvatarBackPose;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.MatrixStack;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.internal.client.render.effect.VfxContexts;
import org.academy.internal.client.render.overlay.WorldLineOverlayPass;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class MixinLevelRenderer {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void academy$beginDirectionalFields(CallbackInfo ignoredCi) {
        ClientAddonHooks.runFrameStarts();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"))
    private void academy$beginWorldEntities(CallbackInfo ignoredCi) {
        WorldLineOverlayPass.beginEntities();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;checkPoseStack(Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void academy$submitEntities(DeltaTracker delta, boolean outline, Camera camera, GameRenderer renderer,
                                       LightTexture light, Matrix4f view, Matrix4f projection,
                                       CallbackInfo ci, @Local PoseStack poseStack) {
        var output = new SubmitNodeCollector(Minecraft.getInstance().renderBuffers().bufferSource());
        if (WorldLineOverlayPass.endEntities()) {
            var state = CameraRenderState.from(camera);
            state.projectionMatrix.set(projection);
            state.viewRotationMatrix.set(view);
            VfxContexts.submit(delta, state, poseStack, output);
            VfxGraphManager.INSTANCE.submitWorldGeometry(poseStack, output,
                    new Vector3f((float) state.pos.x, (float) state.pos.y, (float) state.pos.z));
            NeoForge.EVENT_BUS.post(new LevelRenderEvent(delta.getGameTimeDeltaPartialTick(false),
                    new MatrixStack().setFrom(poseStack.last()), poseStack, output, state.pos));
            AvatarBackPose.clear();
        }
        WorldLineOverlayPass.beginBlockEntities(output);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;checkPoseStack(Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void academy$endBlockEntities(CallbackInfo ignoredCi) {
        WorldLineOverlayPass.endBlockEntities();
    }
}
