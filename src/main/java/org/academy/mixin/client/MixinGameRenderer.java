package org.academy.mixin.client;

import org.academy.api.client.gui.screen.ScreenDispatcher;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.academy.internal.client.ability.mentalout.WideAreaInterferenceClientState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.GlobalSettingsUniform;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.client.gui.animation.AnimationManager;
import org.academy.api.client.hud.HudManager;
import org.academy.api.client.render.Render;
import org.academy.api.client.renderer.RendererManager;
import org.academy.api.client.vanilla.RenderLoopEvent;
import org.academy.api.client.vanilla.WorldCompositeEvent;
import org.academy.internal.client.ability.mentalout.ControlledItemInHandRendererBridge;
import org.academy.internal.client.ability.mentalout.MentalIntrusionClientState;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.ability.teleport.ChunkLeapTransition;
import org.academy.internal.client.ability.mentalout.PlayerControlClientState;
import org.academy.internal.client.render.vfx.SpatialCutFrameProjectionContext;
import org.academy.internal.client.render.vfx.WingAvatarRegistry;
import org.academy.internal.client.render.vfx.WorldEffectsPass;
import org.academy.internal.client.render.vfx.WorldLineOverlayPass;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;


@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    @Unique
    private final SubmitNodeStorage academy$hiddenHudEffectSubmitNodeStorage = new SubmitNodeStorage();
    @Shadow
    @Final
    private Minecraft minecraft;
    @Shadow
    @Final
    private SubmitNodeStorage handAndScreenSubmitNodeStorage;
    @Shadow
    @Final
    private FeatureRenderDispatcher featureRenderDispatcher;
    @Shadow
    @Final
    private GlobalSettingsUniform globalSettingsUniform;

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;tick()V"))
    private void academy$tickVanillaCamera(Camera camera, Operation<Void> original) {
        var player = minecraft.player;
        if (camera.entity() != player || !TemporalClientRuntime.usesLocalPlayerClock(player)) original.call(camera);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;tick()V"))
    private void academy$tickVanillaHands(ItemInHandRenderer hands, Operation<Void> original) {
        if (!TemporalClientRuntime.usesLocalPlayerClock(minecraft.player)) original.call(hands);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$initializeGlobalSettings(CallbackInfo ignoredCi) {
        // Atlas uploads run during the initial reload, before GameRenderer renders its first frame.
        var window = minecraft.getWindow();
        globalSettingsUniform.update(window.getWidth(), window.getHeight(),
                minecraft.options.glintStrength().get(), 0L, DeltaTracker.ZERO, 0, Vec3.ZERO,
                minecraft.options.textureFiltering().get() == TextureFilteringMethod.RGSS);
    }

    @WrapOperation(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"
            )
    )
    private void academy$captureSpatialCutFrameProjection(
            LevelRenderer renderer,
            GraphicsResourceAllocator resourceAllocator,
            DeltaTracker deltaTracker,
            boolean renderOutline,
            CameraRenderState cameraState,
            Matrix4fc modelViewMatrix,
            GpuBufferSlice terrainFog,
            Vector4f fogColor,
            boolean shouldRenderSky,
            Operation<Void> original,
            @Local(name = "projectionMatrix") Matrix4f projectionMatrix
    ) {
        try (var ignored = SpatialCutFrameProjectionContext.push(projectionMatrix)) {
            original.call(renderer, resourceAllocator, deltaTracker, renderOutline, cameraState,
                    modelViewMatrix, terrainFog, fogColor, shouldRenderSky);
        }
    }

    // Iris composites in LevelRenderer; Vitrail does it later in NeoForge's AfterLevel.
    // Both are done here, and the hand has not replaced the world projection or cleared depth.
    @Inject(method = "renderLevel", at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=hand"))
    private void academy$compositeWorldEffects(CallbackInfo ci,
                                              @Local CameraRenderState cameraState,
                                              @Local(name = "projectionMatrix") Matrix4f projectionMatrix) {
        WorldEffectsPass.render(cameraState, projectionMatrix);
        WorldLineOverlayPass.renderWorld(featureRenderDispatcher, cameraState.viewRotationMatrix);
    }

    @WrapOperation(method = "extractCamera", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/fog/FogRenderer;setupFog(Lnet/minecraft/client/Camera;ILnet/minecraft/client/DeltaTracker;FLnet/minecraft/client/multiplayer/ClientLevel;)Lnet/minecraft/client/renderer/fog/FogData;"))
    private FogData academy$extendRtsDistanceFog(
            FogRenderer renderer, Camera camera,
            int chunks, DeltaTracker delta, float darkness, ClientLevel level,
            Operation<FogData> original) {
        var fog = original.call(renderer, camera, chunks, delta, darkness, level);
        if (WideAreaInterferenceClientState.isRtsView()
                && camera.getFluidInCamera() == FogType.ATMOSPHERIC
                && !(camera.entity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS)
                || living.hasEffect(MobEffects.DARKNESS)))) {
            var distance = (float) camera.position().distanceTo(
                    WideAreaInterferenceClientState.focusPosition());
            fog.renderDistanceStart += distance;
            fog.renderDistanceEnd += distance;
            fog.environmentalStart += distance;
            fog.environmentalEnd += distance;
            fog.skyEnd += distance;
            fog.cloudEnd += distance;
        }
        return fog;
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void onFrameUpdate(CallbackInfo ignoredCi) {
        AnimationManager.INSTANCE.onFrameUpdate();
        NeoForge.EVENT_BUS.post(new RenderLoopEvent());
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void academy$beginPlatinumCosmosFrame(DeltaTracker ignoredDeltaTracker, CallbackInfo ignoredCi) {
        assert minecraft.level != null;
        WorldLineOverlayPass.beginFrame(minecraft.level);
        WingAvatarRegistry.beginFrame();
    }

    @Inject(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V")
    )
    private void beforeGuiRender(DeltaTracker ignoredDeltaTracker, boolean advanceGameTime, CallbackInfo ignoredCi) {
        ChunkLeapTransition.render();
        var resourcesLoaded = minecraft.isGameLoadFinished();
        var shouldRenderLevel = resourcesLoaded && advanceGameTime && minecraft.level != null;
        if (shouldRenderLevel) HudManager.INSTANCE.render();
        HudManager.INSTANCE.submitAfterHotbar();
        ScreenDispatcher.beforeGuiRender();
    }

    @Inject(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V", shift = At.Shift.AFTER)
    )
    private void afterGuiRender(DeltaTracker ignoredDeltaTracker, boolean ignoredAdvanceGameTime, CallbackInfo ignoredCi) {
        NeoForge.EVENT_BUS.post(new WorldCompositeEvent());
        if (minecraft.isGameLoadFinished() && ignoredAdvanceGameTime && minecraft.level != null) HudManager.INSTANCE.renderTerminal();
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

    @Inject(
            method = "renderItemInHand",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$hideMentalIntrusionHands(
            CameraRenderState cameraState,
            float deltaPartialTick,
            Matrix4fc modelViewMatrix,
            CallbackInfo ci
    ) {
        if (PlayerControlClientState.isController()) {
            var entity = PlayerControlClientState.controlledViewEntity();
            var state = PlayerControlClientState.targetViewState();
            if (entity instanceof AbstractClientPlayer player && state != null && !cameraState.isPanoramicMode
                    && minecraft.options.getCameraType().isFirstPerson() && !cameraState.entityRenderState.isSleeping
                    && !minecraft.gameRenderer.gameRenderState().guiRenderState.isHudHidden
                    && minecraft.gameMode != null && minecraft.gameMode.getPlayerMode() != GameType.SPECTATOR) {
                var poseStack = new PoseStack();
                poseStack.pushPose();
                poseStack.mulPose(modelViewMatrix.invert(new Matrix4f()));
                var modelViewStack = RenderSystem.getModelViewStack();
                modelViewStack.pushMatrix().mul(modelViewMatrix);
                ((ControlledItemInHandRendererBridge) minecraft.gameRenderer.itemInHandRenderer)
                        .academy$submitControlledHands(
                                player,
                                state,
                                deltaPartialTick,
                                poseStack,
                                handAndScreenSubmitNodeStorage,
                                minecraft.getEntityRenderDispatcher().getPackedLightCoords(
                                        player, deltaPartialTick
                                )
                        );
                featureRenderDispatcher.renderAllFeatures(handAndScreenSubmitNodeStorage);
                modelViewStack.popMatrix();
                poseStack.popPose();
            }
            ci.cancel();
        } else if (MentalIntrusionClientState.isActive()) {
            ci.cancel();
        } else if (ChunkLeapGodView.isActive()) {
            // Detached overhead camera: the held items belong to a viewpoint that is no longer in use.
            ci.cancel();
        }
    }

    @Inject(
            method = "renderItemInHand",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;submitHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/player/LocalPlayer;I)V"
            ),
            locals = LocalCapture.CAPTURE_FAILSOFT
    )
    private void onRenderItemInHand(
            CameraRenderState ignoredCameraState,
            float deltaPartialTick,
            Matrix4fc ignoredModelViewMatrix,
            CallbackInfo ignoredCi,
            PoseStack poseStack,
            Matrix4fStack ignoredModelViewStack
    ) {
        var player = minecraft.player;
        if (player == null) return;
        RendererManager.renderEffectFirstPerson(
                poseStack,
                handAndScreenSubmitNodeStorage,
                player,
                minecraft.getEntityRenderDispatcher().getPackedLightCoords(
                        player, deltaPartialTick
                ),
                deltaPartialTick
        );
    }

    @Inject(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GameRenderer;renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;FLorg/joml/Matrix4fc;)V",
                    shift = At.Shift.AFTER
            )
    )
    private void renderFirstPersonEffectsWithHiddenHud(DeltaTracker deltaTracker, CallbackInfo ignoredCi) {
        var player = minecraft.player;
        var gameMode = minecraft.gameMode;
        if (player == null || gameMode == null || gameMode.getPlayerMode() == GameType.SPECTATOR) return;

        var gameRenderState = minecraft.gameRenderer.gameRenderState();
        if (!gameRenderState.guiRenderState.isHudHidden
                || !gameRenderState.optionsRenderState.cameraType.isFirstPerson()) return;

        var cameraState = gameRenderState.levelRenderState.cameraRenderState;
        if (cameraState.isPanoramicMode || cameraState.entityRenderState.isSleeping) return;

        var partialTick = minecraft.gameRenderer.mainCamera().getCameraEntityPartialTicks(deltaTracker);
        RendererManager.renderEffectFirstPersonWithHiddenHud(
                new PoseStack(),
                academy$hiddenHudEffectSubmitNodeStorage,
                player,
                minecraft.getEntityRenderDispatcher().getPackedLightCoords(player, partialTick),
                partialTick
        );
        featureRenderDispatcher.renderAllFeatures(academy$hiddenHudEffectSubmitNodeStorage);
    }
}
