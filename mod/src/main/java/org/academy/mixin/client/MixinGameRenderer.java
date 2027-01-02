package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.util.LightCoordsUtil;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.gui.screen.ScreenDispatcher;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.post.DirectionalFieldRenderer;
import org.academy.api.client.render.post.GlowEffect;
import org.academy.api.client.render.post.PostEffect;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.shape.FirstPersonHandSurface;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.api.client.render.vfxgraph.shape.ThirdPersonItemSurface;
import org.academy.api.client.vanilla.RenderLoopEvent;
import org.academy.api.client.vanilla.WorldCompositeEvent;
import org.academy.internal.client.ability.electromaster.mine.MineDetectClient;
import org.academy.internal.client.ability.teleport.ChunkLeapTransition;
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
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.OptionalDouble;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    @Shadow
    @Final
    private Minecraft minecraft;
    @Shadow
    @Final
    private FeatureRenderDispatcher featureRenderDispatcher;

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;tick()V"))
    private void academy$tickCamera(Camera camera, Operation<Void> original) {
        var player = minecraft.player;
        if (camera.entity() != player || !TemporalClientRuntime.usesLocalPlayerClock(player)) original.call(camera);
    }

    @WrapOperation(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZZ)V"
            )
    )
    private void renderLevel(
            LevelRenderer renderer,
            GraphicsResourceAllocator resourceAllocator,
            boolean renderOutline,
            CameraRenderState cameraState,
            GpuBufferSlice terrainFog,
            Vector4f fogColor,
            boolean shouldRenderSky,
            boolean consistentDepthRequired,
            Operation<Void> original,
            @Local(name = "projectionMatrix") Matrix4f projectionMatrix
    ) {
        try (var ignored = FrameProjectionContext.push(projectionMatrix)) {
            original.call(renderer, resourceAllocator, renderOutline, cameraState,
                    terrainFog, fogColor, shouldRenderSky, consistentDepthRequired);
            WorldLineOverlayPass.renderWorld(
                    featureRenderDispatcher,
                    cameraState.viewRotationMatrix
            );
        }
    }

    @WrapOperation(method = "extractCamera", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/fog/FogRenderer;setupFog(Lnet/minecraft/client/Camera;ILnet/minecraft/client/DeltaTracker;FLnet/minecraft/client/multiplayer/ClientLevel;)Lnet/minecraft/client/renderer/fog/FogData;"))
    private FogData extractCamera(
            FogRenderer renderer, Camera camera,
            int renderDistanceInChunks, DeltaTracker deltaTracker, float darkenWorldAmount, ClientLevel level,
            Operation<FogData> original) {
        var fog = original.call(renderer, camera, renderDistanceInChunks, deltaTracker, darkenWorldAmount, level);
        ClientAddonHooks.updateFog(camera, fog);
        return fog;
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void render(CallbackInfo ignoredCi) {
        NeoForge.EVENT_BUS.post(new RenderLoopEvent());
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void renderLevelBefore(CallbackInfo ignoredCi) {
        assert minecraft.level != null;
        WorldLineOverlayPass.beginFrame(minecraft.level);
        HumanoidSurfacePose.beginFrame();
        ThirdPersonItemSurface.beginFrame();
        FirstPersonHandSurface.beginFrame();
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
    private void academy$beginFirstPersonHands(CameraRenderState cameraState, PlayerRenderState playerState,
                                               GpuTextureView depthTextureView, CallbackInfo ci) {
        if (playerState.getRenderDataOrDefault(ClientAddonHooks.HIDE_FIRST_PERSON_HANDS, false)) ci.cancel();
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void academy$renderFirstPersonVfx(
            CameraRenderState cameraState,
            PlayerRenderState playerState,
            GpuTextureView depthTextureView,
            CallbackInfo ignoredCi
    ) {
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTextureView();
        if (target != null) {
            var player = minecraft.player;
            if (player != null && playerState.hasPlayer && !cameraState.isPanoramicMode
                    && minecraft.options.getCameraType().isFirstPerson() && !player.isSpectator() && !player.isSleeping()) {
                var output = new SubmitNodeStorage();
                var poses = new PoseStack();
                var partial = cameraState.cameraEntityPartialTicks;
                var hidden = minecraft.gameRenderer.gameRenderState().guiRenderState.isHudHidden;
                WingFirstPersonBridge.renderFirstPerson(poses, output, player, LightCoordsUtil.FULL_BRIGHT, partial, hidden);
                ElectromasterWeaponFirstPersonBridge.renderFirstPerson(poses, output, player, LightCoordsUtil.FULL_BRIGHT, partial);
                if (!hidden)
                    LightShieldEffectRenderer.renderFirstPerson(poses, output, player, LightCoordsUtil.FULL_BRIGHT, partial);
                try (var frame = featureRenderDispatcher.prepareFrame(output);
                     var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                             () -> "Academy first person", target, Optional.empty(), depthTextureView, OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(pass);
                    FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                }
            }
            BioelectricOperation.Client.HandVisuals.render(target, depthTextureView, cameraState);
        }
        if (BioelectricOperation.Client.HandVisuals.hasGlow()) {
            var glowTarget = GlowEffect.glowTarget();
            BioelectricOperation.Client.HandVisuals.renderGlow(
                    glowTarget.getColorTextureView(), depthTextureView, cameraState);
            GlowEffect.getInstance().finishHandGlow();
        }
    }

    @Inject(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GameRenderer;render3dHud(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/OptionsRenderState;Z)V"
            )
    )
    private void renderLevelAfter(CallbackInfo ci, @Local(name = "cameraState") CameraRenderState cameraState,
                                  @Local(name = "projectionMatrix") Matrix4f projectionMatrix) {
        ClientAddonHooks.captureCamera(cameraState);
        var mainTarget = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var target = mainTarget.getColorTextureView();
        if (target != null) {
            var graphCamera = GraphCamera.fromGameCamera(
                    cameraState.pos, cameraState.viewRotationMatrix, projectionMatrix
            );
            VfxGraphManager.INSTANCE.renderFrame(target, mainTarget.getDepthTextureView(), graphCamera);
            VfxGraphManager.INSTANCE.renderScreenFlashFrame(target);
        }
        SpacialExcision.Client.Vfx.prepareSourceValidation();
        var worldView = RenderSystem.getModelViewStack();
        worldView.pushMatrix().set(cameraState.viewRotationMatrix);
        try {
            PostEffect.pre();
        } finally {
            worldView.popMatrix();
        }
        if (target != null) {
            VfxGraphManager.INSTANCE.renderDistortionFrame(target);
        }
        SpacialExcision.Client.Vfx.renderPost();
        var interferenceFields = ClientAddonHooks.collectInterferenceFields();
        DirectionalFieldRenderer.renderStyled(cameraState.pos,
                cameraState.viewRotationMatrix, cameraState.projectionMatrix,
                interferenceFields);
        GlowEffect.getInstance().captureDepth();
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix().mul(cameraState.viewRotationMatrix);
        try {
            GlowEffect.getInstance().begin();
        } finally {
            modelView.popMatrix();
        }
        GlowEffect.getInstance().finish();
        PostEffect.post();
        MineDetectClient.render(cameraState.pos, cameraState.viewRotationMatrix, cameraState.projectionMatrix);
    }

    @Inject(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V")
    )
    private void endFrame(CallbackInfo ignoredCi) {
        ChunkLeapTransition.render();
        if (minecraft.gameRenderer.gameRenderState().shouldRenderLevel) HudManager.INSTANCE.render();
        NeoForge.EVENT_BUS.post(new WorldCompositeEvent());
        HudManager.INSTANCE.submitAfterHotbar();
        ScreenDispatcher.beforeGuiRender();
    }

    @Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"))
    private void academy$renderTerminal(CallbackInfo ignoredCi) {
        if (minecraft.gameRenderer.gameRenderState().shouldRenderLevel) HudManager.INSTANCE.renderTerminal();
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/resource/CrossFrameResourcePool;endFrame()V"))
    private void onRender(CallbackInfo ignoredCi) {
        Render.Buffers.getResourcePool().endFrame();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void onClose(CallbackInfo ignoredCi) {
        ChunkLeapTransition.clear();
        Render.Buffers.getResourcePool().close();
    }
}
