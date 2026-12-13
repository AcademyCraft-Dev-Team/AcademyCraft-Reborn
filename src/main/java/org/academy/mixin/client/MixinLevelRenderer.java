package org.academy.mixin.client;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.MatrixStack;
import org.academy.api.client.render.post.GlowEffect;
import org.academy.api.client.render.post.PostEffect;
import org.academy.api.client.render.vfx.VfxContexts;
import org.academy.api.client.render.vfx.VfxManager;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.internal.client.ability.aeromanip.HighSpeedJetHighlightClient;
import org.academy.internal.client.ability.mentalout.MentaloutRosterClientState;
import org.academy.internal.client.ability.mentalout.WideAreaInterferenceClientState;
import org.academy.internal.client.render.vfx.SpacialExcisionVfxClient;
import org.academy.internal.client.render.vfx.SpatialCutFrameProjectionContext;
import org.academy.internal.client.render.vfx.WorldLineOverlayPass;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class MixinLevelRenderer {
    @Inject(method = "render", at = @At("HEAD"))
    private void academy$beginDirectionalFields(CallbackInfo ci) {
        org.academy.internal.client.render.vfx.InterferenceFieldClient.beginFrame();
    }
    @Inject(
            // 在 iris$endLevelRender 之后调用以兼容 Iris 喵
            order = Integer.MAX_VALUE,
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;"
            )
    )
    private void renderLevel(
            GraphicsResourceAllocator resourceAllocator,
            DeltaTracker deltaTracker,
            boolean renderOutline,
            CameraRenderState cameraState,
            Matrix4fc modelViewMatrix,
            GpuBufferSlice terrainFog,
            Vector4f fogColor,
            boolean shouldRenderSky,
            CallbackInfo ci
    ) {
        WideAreaInterferenceClientState.captureRenderCamera(
                cameraState.pos,
                cameraState.viewRotationMatrix,
                cameraState.projectionMatrix
        );
        VfxManager.INSTANCE.renderFrame();
        var mainTarget = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var target = mainTarget.getColorTextureView();
        if (target != null) {
            var frameProjection = SpatialCutFrameProjectionContext.currentCopy();
            var graphCamera = GraphCamera.fromGameCamera(
                    new Vector3f((float) cameraState.pos.x, (float) cameraState.pos.y, (float) cameraState.pos.z),
                    new Matrix4f(cameraState.viewRotationMatrix),
                    frameProjection == null ? new Matrix4f(cameraState.projectionMatrix) : frameProjection
            );
            VfxGraphManager.INSTANCE.renderFrame(target, mainTarget.getDepthTextureView(), graphCamera);
        }
        SpacialExcisionVfxClient.prepareSourceValidation();
        PostEffect.pre();
        SpacialExcisionVfxClient.renderPost();
        org.academy.api.client.render.post.WorldSurfaceMasks.renderEntities();
        org.academy.api.client.render.post.DirectionalFieldRenderer.renderStyled(cameraState.pos,
                cameraState.viewRotationMatrix, cameraState.projectionMatrix,
                org.academy.internal.client.render.vfx.InterferenceFieldClient.styledAreas());
        GlowEffect.getInstance().process();
        PostEffect.post();
        org.academy.internal.client.ability.electromaster.mine.MineDetectClient.render(
                cameraState.pos, cameraState.viewRotationMatrix, cameraState.projectionMatrix);
        org.academy.internal.client.ability.aeromanip.FlowSenseClient.render(
                cameraState.pos, cameraState.viewRotationMatrix, cameraState.projectionMatrix);
    }

    @Inject(method = "submitBlockEntities", at = @At("HEAD"))
    private void academy$beginBlockEntities(PoseStack poses, LevelRenderState state, SubmitNodeCollector output, CallbackInfo ci) {
        WorldLineOverlayPass.beginBlockEntities(output);
    }

    @Inject(method = "submitBlockEntities", at = @At("RETURN"))
    private void academy$endBlockEntities(CallbackInfo ci) {
        WorldLineOverlayPass.endBlockEntities();
    }

    @Inject(method = "submitEntities", at = @At("RETURN"))
    private void submitEntities(
            PoseStack poseStack,
            LevelRenderState levelRenderState,
            SubmitNodeCollector output,
            CallbackInfo ci
    ) {
        if (WideAreaInterferenceClientState.isRtsView()
                || MentaloutRosterClientState.hasControlledTargets()
                || HighSpeedJetHighlightClient.hasEntityHighlights()) {
            levelRenderState.shouldShowEntityOutlines = true;
        }
        VfxContexts.submit(
                Minecraft.getInstance().getDeltaTracker(),
                levelRenderState.cameraRenderState
        );
        VfxManager.INSTANCE.submitWorldGeometry(poseStack, output);
        var event = new LevelRenderEvent(
                Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false),
                new MatrixStack().setFrom(poseStack.last()),
                poseStack,
                output,
                levelRenderState.cameraRenderState.pos
        );
        NeoForge.EVENT_BUS.post(event);
    }
}
