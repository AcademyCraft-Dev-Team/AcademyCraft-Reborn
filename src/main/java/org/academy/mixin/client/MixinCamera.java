package org.academy.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.client.animation.AbilityDeveloperSleepClient;
import org.academy.internal.client.animation.SkillCastCameraImpulse;
import org.academy.internal.client.ability.mentalout.CameraSmoothingBridge;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.ability.mentalout.PlayerControlClientState;
import org.academy.internal.client.ability.mentalout.WideAreaInterferenceClientState;
import org.academy.internal.client.render.vfx.CameraShakeManager;
import org.academy.internal.client.time.ProtectedView;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalReplayClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class MixinCamera implements CameraSmoothingBridge {
    @Shadow protected abstract void move(float forwards, float up, float right);
    @Shadow private boolean detached;
    @Shadow private float getMaxZoom(float distance) { throw new AssertionError(); }

    @Inject(method = "getCameraEntityPartialTicks", at = @At("RETURN"), cancellable = true)
    private void academy$sampleTemporalCamera(DeltaTracker ignoredDeltaTracker, CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(TemporalClientRuntime.cameraPhase(cir.getReturnValueF(), Camera.class.cast(this)));
    }

    @Inject(method = "alignWithEntity", at = @At("HEAD"), cancellable = true)
    private void academy$protectAlignment(float phase, CallbackInfo ci) {
        if (!TemporalClientRuntime.protectsCamera(Camera.class.cast(this))) return;
        academy$alignPlayer(phase);
        ci.cancel();
    }

    @Unique
    private void academy$alignProtected(float phase) {
        academy$alignPlayer(phase);
        academy$applyControl();
        academy$applyInterference();
        academy$applyGodView();
        academy$shake();
        academy$applyPod(Minecraft.getInstance().getDeltaTracker());
    }

    @Unique
    private void academy$alignPlayer(float phase) {
        var camera = Camera.class.cast(this);
        var entity = camera.entity();
        if (entity == null) return;
        academy$setReplayRotation(entity.getViewYRot(phase), entity.getViewXRot(phase), 0);
        academy$setPosition(ProtectedView.eye(entity, phase, Mth.lerp(phase, eyeHeightOld, eyeHeight)));
        academy$applyReplay(phase);
        var mode = Minecraft.getInstance().options.getCameraType();
        detached = !mode.isFirstPerson();
        if (detached) {
            if (mode.isMirrored()) academy$setReplayRotation(camera.yRot() + 180.0F, -camera.xRot(), -camera.getRoll());
            float distance = ProtectedView.distance(entity);
            move(academy$skipCollision() ? -distance : -getMaxZoom(distance), 0, 0);
        } else if (entity instanceof LivingEntity living && living.isSleeping()) {
            var direction = living.getBedOrientation();
            academy$setReplayRotation(direction == null ? 0 : direction.toYRot() - 180.0F, 0, 0);
            move(0, 0.15F, 0);
        }
    }

    @Unique
    private boolean academy$skipCollision() {
        return WideAreaInterferenceClientState.hasCameraOverride() || ChunkLeapGodView.shouldOverrideCamera();
    }

    @Shadow
    private float depthFar;
    @Shadow
    private float eyeHeight;
    @Shadow
    private float eyeHeightOld;
    @Shadow
    private float fovModifier;
    @Shadow
    private float oldFovModifier;

    @Invoker("setRotation")
    protected abstract void academy$setRotation(float yRot, float xRot);

    @Invoker("setRotation")
    protected abstract void academy$setReplayRotation(float yRot, float xRot, float roll);

    @Invoker("setPosition")
    protected abstract void academy$setPosition(Vec3 position);

    // Apply the same interpolated base as the body before vanilla offsets the third-person camera.
    @Inject(method = "alignWithEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", shift = At.Shift.AFTER))
    private void academy$alignReplayCamera(float partialTick, CallbackInfo ignoredCi) {
        academy$applyReplay(partialTick);
    }

    @Unique
    private void academy$applyReplay(float partialTick) {
        var camera = Camera.class.cast(this);
        var entity = camera.entity();
        if (entity == null || !TemporalAnimationHistory.playing(entity)) return;
        float frame = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var anchor = TemporalReplayClient.interpolatedAnchor(entity, frame);
        float height = TemporalAnimationHistory.eyeHeight(entity, frame, Mth.lerp(partialTick, eyeHeightOld, eyeHeight));
        academy$setPosition((anchor == null ? entity.position() : anchor.position()).add(0, height, 0));
        if (anchor == null) return;
        // Preserve any camera-angle offsets applied by NeoForge viewport listeners.
        academy$setReplayRotation(camera.yRot() + Mth.wrapDegrees(anchor.yaw() - entity.getViewYRot(partialTick)),
                camera.xRot() + anchor.pitch() - entity.getViewXRot(partialTick), camera.getRoll());
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void academy$sampleReplayCamera(CameraRenderState renderState, float partialTick, CallbackInfo ignoredCi) {
        academy$finishProtected(renderState, partialTick);
    }

    @Unique
    private void academy$finishProtected(CameraRenderState renderState, float partialTick) {
        if (academy$skipCollision()) renderState.smartCull = false;
        AbilityDeveloperSleepClient.stabilizeCamera(Camera.class.cast(this), renderState);
        if (!TemporalReplayClient.active()) return;
        var entity = Camera.class.cast(this).entity();
        if (entity != null) {
            TemporalAnimationHistory.camera(entity, renderState.entityRenderState,
                    Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false),
                    Mth.lerp(partialTick, eyeHeightOld, eyeHeight));
        }
    }

    @Override
    public CameraSmoothingState academy$captureSmoothingState() {
        return new CameraSmoothingState(eyeHeight, eyeHeightOld, fovModifier, oldFovModifier);
    }

    @Override
    public void academy$restoreSmoothingState(CameraSmoothingState state) {
        eyeHeight = state.eyeHeight();
        eyeHeightOld = state.previousEyeHeight();
        fovModifier = state.fovModifier();
        oldFovModifier = state.previousFovModifier();
    }

    @Inject(
            method = "update",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V",
                    shift = At.Shift.AFTER
            )
    )
    private void academy$applyControlledPlayerView(DeltaTracker ignoredDeltaTracker, CallbackInfo ignoredCi) {
        academy$applyControl();
    }

    @Unique
    private void academy$applyControl() {
        if (PlayerControlClientState.hasControllerView()) {
            academy$setRotation(
                    PlayerControlClientState.controllerViewYaw(),
                    PlayerControlClientState.controllerViewPitch()
            );
        }
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void academy$applySkyStrikeShake(DeltaTracker ignoredDeltaTracker, CallbackInfo ignoredCi) {
        academy$shake();
    }

    @Unique
    private void academy$shake() {
        var offset = CameraShakeManager.sample();
        var castImpulse = SkillCastCameraImpulse.sample();
        if (offset.isZero() && castImpulse.isZero()) return;
        var camera = Camera.class.cast(this);
        float yaw = camera.yRot() + offset.yaw() + castImpulse.rollDeg() * 0.35f;
        float pitch = Mth.clamp(
                camera.xRot() + offset.pitch() + castImpulse.pitchDeg(), -90.0f, 90.0f);
        academy$setRotation(yaw, pitch);
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void academy$alignWithAbilityDeveloperPod(DeltaTracker deltaTracker, CallbackInfo ignoredCi) {
        academy$applyPod(deltaTracker);
    }

    @Unique
    private void academy$applyPod(DeltaTracker deltaTracker) {
        var camera = Camera.class.cast(this);
        if (camera.entity() == null) return;
        var adjustment = AbilityDeveloperSleepClient.cameraAdjustment(
                camera,
                deltaTracker.getGameTimeDeltaPartialTick(false)
        );
        if (adjustment == null) return;
        academy$setPosition(adjustment.position());
        academy$setRotation(camera.yRot(), camera.xRot() + adjustment.pitchOffset());
    }

    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V", shift = At.Shift.AFTER))
    private void academy$applyWideAreaInterferenceCamera(DeltaTracker ignoredDeltaTracker, CallbackInfo ignoredCi) {
        academy$applyInterference();
    }

    @Unique
    private void academy$applyInterference() {
        if (!WideAreaInterferenceClientState.hasCameraOverride()) return;
        if (WideAreaInterferenceClientState.isRtsView()) {
            WideAreaInterferenceClientState.advanceFrame();
            depthFar = Math.max(depthFar, (float) WideAreaInterferenceClientState.pickDistance());
        }
        academy$setPosition(WideAreaInterferenceClientState.cameraPosition());
        academy$setRotation(
                WideAreaInterferenceClientState.cameraYaw(),
                WideAreaInterferenceClientState.cameraPitch()
        );
    }

    /**
     * Places the camera above the inspected location for the 区块跃迁 god view.
     *
     * <p>Same technique as the wide-area view: override the camera after vanilla has aligned it with the
     * player, so the real renderer draws the target while the player entity stays where it is. The far clip
     * is pushed out because the camera sits high above the ground it is looking at.
     */
    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V", shift = At.Shift.AFTER))
    private void academy$applyChunkLeapGodView(DeltaTracker ignoredDeltaTracker, CallbackInfo ignoredCi) {
        academy$applyGodView();
    }

    @Unique
    private void academy$applyGodView() {
        if (!ChunkLeapGodView.shouldOverrideCamera()) return;
        depthFar = Math.max(depthFar, (float) ChunkLeapGodView.farExtra());
        academy$setPosition(ChunkLeapGodView.cameraPosition());
        academy$setRotation(ChunkLeapGodView.cameraYaw(), ChunkLeapGodView.cameraPitch());
    }

    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void academy$ignoreDetachedViewCollision(
            float requestedDistance,
            CallbackInfoReturnable<Float> cir
    ) {
        if (academy$skipCollision()) {
            cir.setReturnValue(requestedDistance);
        }
    }

}
