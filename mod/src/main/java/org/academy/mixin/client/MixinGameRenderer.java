package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.gui.screen.ScreenDispatcher;
import org.academy.api.client.gui.frame.UiFrame;
import org.academy.api.client.render.gpu.Graphics;
import org.academy.api.client.render.post.DirectionalFieldRenderer;
import org.academy.api.client.render.post.GlowEffect;
import org.academy.api.client.render.post.PostEffect;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.shape.FirstPersonHandSurface;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.api.client.render.vfxgraph.shape.ThirdPersonItemSurface;
import org.academy.api.client.vanilla.RenderLoopEvent;
import org.academy.api.client.vanilla.WorldCompositeEvent;
import org.academy.internal.client.ability.electromaster.mine.MineDetectClient;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.ability.teleport.ChunkLeapTransition;
import org.academy.internal.client.animation.CameraStateCapture;
import org.academy.internal.client.hud.HudManager;
import org.academy.internal.client.render.effect.FrameProjectionContext;
import org.academy.internal.client.render.overlay.WorldLineOverlayPass;
import org.academy.internal.client.render.vfx.ElectromasterWeaponFirstPersonBridge;
import org.academy.internal.client.render.vfx.WingFirstPersonBridge;
import org.academy.internal.client.renderer.effect.LightShieldEffectRenderer;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.common.ability.electromaster.skills.lv4.BioelectricOperation;
import org.academy.internal.common.ability.teleport.skills.lv5.SpacialExcision;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    @Shadow @Final Minecraft minecraft;

    @Inject(method = "getDepthFar", at = @At("RETURN"), cancellable = true)
    private void academy$extendChunkLeapView(CallbackInfoReturnable<Float> callback) {
        if (ChunkLeapGodView.shouldOverrideCamera()) {
            callback.setReturnValue(Math.max(callback.getReturnValueF(), (float) ChunkLeapGodView.farExtra()));
        }
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;tick()V"))
    private void academy$tickCamera(Camera camera, Operation<Void> original) {
        var player = minecraft.player;
        if (camera.getEntity() != player || !TemporalClientRuntime.usesLocalPlayerClock(player)) original.call(camera);
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
    private void academy$renderWorld(LevelRenderer renderer, DeltaTracker delta, boolean renderOutline,
                                     Camera camera, GameRenderer gameRenderer, LightTexture light,
                                     Matrix4f view, Matrix4f projection, Operation<Void> original) {
        try (var ignored = FrameProjectionContext.push(projection)) {
            original.call(renderer, delta, renderOutline, camera, gameRenderer, light, view, projection);
            WorldLineOverlayPass.renderWorld(view);
            var state = CameraRenderState.from(camera);
            state.viewRotationMatrix.set(view);
            state.projectionMatrix.set(projection);
            ((CameraStateCapture) camera).academy$finishCamera(state, minecraft.getTimer());
            academy$finishWorld(state);
        }
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void academy$beginFrame(CallbackInfo ignoredCi) {
        HudManager.INSTANCE.beginFrame();
        UiFrame.INSTANCE.onGameFrame();
        NeoForge.EVENT_BUS.post(new RenderLoopEvent());
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void academy$beginWorld(CallbackInfo ignoredCi) {
        assert minecraft.level != null;
        WorldLineOverlayPass.beginFrame(minecraft.level);
        HumanoidSurfacePose.beginFrame();
        ThirdPersonItemSurface.beginFrame();
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"))
    private void academy$beginFirstPersonHands(CallbackInfo ignoredCi) {
        FirstPersonHandSurface.beginFrame();
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void academy$renderFirstPersonVfx(Camera camera, float partial, Matrix4f ignoredView, CallbackInfo ignoredCi) {
        var cameraState = CameraRenderState.from(camera);
        ((CameraStateCapture) camera).academy$finishCamera(cameraState, minecraft.getTimer());
        var main = minecraft.getMainRenderTarget();
        var depth = Graphics.depthView(main);
        if (depth == null) return;
        var player = minecraft.player;
        if (player != null && !cameraState.isPanoramicMode && minecraft.options.getCameraType().isFirstPerson()
                && !player.isSpectator() && !player.isSleeping()) {
            var buffers = minecraft.renderBuffers().bufferSource();
            var output = new SubmitNodeCollector(buffers);
            var poses = new PoseStack();
            var hidden = minecraft.options.hideGui;
            WingFirstPersonBridge.renderFirstPerson(poses, output, player, LightTexture.FULL_BRIGHT, partial, hidden);
            ElectromasterWeaponFirstPersonBridge.renderFirstPerson(poses, output, player, LightTexture.FULL_BRIGHT, partial);
            if (!hidden) LightShieldEffectRenderer.renderFirstPerson(poses, output, player, LightTexture.FULL_BRIGHT, partial);
            buffers.endBatch();
        }
        BioelectricOperation.Client.HandVisuals.render(Graphics.colorView(main), depth, cameraState);
        if (BioelectricOperation.Client.HandVisuals.hasGlow()) {
            var glowTarget = GlowEffect.glowTarget();
            BioelectricOperation.Client.HandVisuals.renderGlow(Graphics.colorView(glowTarget), depth, cameraState);
            GlowEffect.getInstance().finishHandGlow();
        }
    }

    @Unique
    private void academy$finishWorld(CameraRenderState cameraState) {
        ClientAddonHooks.captureCamera(cameraState);
        var mainTarget = minecraft.getMainRenderTarget();
        var target = Graphics.colorView(mainTarget);
        var graphCamera = GraphCamera.fromGameCamera(
                cameraState.pos, cameraState.viewRotationMatrix, cameraState.projectionMatrix);
        VfxGraphManager.INSTANCE.renderFrame(target, Graphics.depthView(mainTarget), graphCamera);
        VfxGraphManager.INSTANCE.renderScreenFlashFrame(target);
        SpacialExcision.Client.Vfx.prepareSourceValidation();
        var worldView = RenderSystem.getModelViewStack();
        worldView.pushMatrix().set(cameraState.viewRotationMatrix);
        RenderSystem.applyModelViewMatrix();
        try {
            PostEffect.pre();
            VfxGraphManager.INSTANCE.renderDistortionFrame(target);
            SpacialExcision.Client.Vfx.renderPost();
            WorldSurfaceMasks.captureMasks();
            var interferenceFields = ClientAddonHooks.collectInterferenceFields();
            DirectionalFieldRenderer.renderStyled(cameraState.pos, cameraState.viewRotationMatrix,
                    cameraState.projectionMatrix, interferenceFields);
            GlowEffect.getInstance().captureDepth();
            GlowEffect.getInstance().begin();
        } finally {
            worldView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
        GlowEffect.getInstance().finish();
        PostEffect.post();
        MineDetectClient.render(cameraState.pos, cameraState.viewRotationMatrix, cameraState.projectionMatrix);
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Gui;render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V"))
    private void academy$renderHud(CallbackInfo ignoredCi) {
        ChunkLeapTransition.render();
        HudManager.INSTANCE.extract(Minecraft.getInstance());
        HudManager.INSTANCE.render();
    }

    @Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/gui/GuiGraphics;flush()V"))
    private void academy$endFrame(CallbackInfo ignoredCi) {
        NeoForge.EVENT_BUS.post(new WorldCompositeEvent());
        HudManager.INSTANCE.renderTerminal();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void academy$finishFrame(CallbackInfo ignoredCi) {
        try {
            ScreenDispatcher.finishFrame();
        } finally {
            HudManager.INSTANCE.finishFrame();
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void academy$onClose(CallbackInfo ignoredCi) {
        ChunkLeapTransition.clear();
    }
}
