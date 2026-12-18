package org.academy.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.animation.AbilityDeveloperSleepClient;
import org.academy.internal.client.render.camera.CameraShakeManager;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.time.TemporalReplayClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow private float eyeHeight;
    @Shadow private float eyeHeightOld;
    @Shadow protected abstract void setRotation(float yaw, float pitch, float roll);

    @Inject(method = {"setPosition", "setRotation", "move", "setEntity"}, at = @At("HEAD"), cancellable = true)
    private void academy$guardCameraMutation(CallbackInfo ci) {
        if (TemporalClientRuntime.useMixinInput()
                && TemporalClientRuntime.shouldBlockCameraMutation((Camera) (Object) this)) ci.cancel();
    }

    @Inject(method = "isDetached", at = @At("RETURN"), cancellable = true)
    private void academy$guardCameraMode(CallbackInfoReturnable<Boolean> cir) {
        if (!TemporalClientRuntime.useMixinInput() || !TemporalClientRuntime.isLocalExternallyImmune()) return;
        var minecraft = Minecraft.getInstance();
        if (minecraft.gameRenderer.mainCamera() == (Object) this) {
            cir.setReturnValue(!minecraft.options.getCameraType().isFirstPerson());
        }
    }

    @Inject(method = "getCameraEntityPartialTicks", at = @At("RETURN"), cancellable = true)
    private void academy$sampleTemporalCamera(DeltaTracker deltaTracker, CallbackInfoReturnable<Float> cir) {
        var entity = ((Camera) (Object) this).entity();
        if (entity != null && TemporalEntityPresentation.hold(entity)) {
            cir.setReturnValue(1.0F);
        } else if (entity instanceof LocalPlayer player) {
            cir.setReturnValue(TemporalClientRuntime.sampleLocalPlayerPhase(player, cir.getReturnValueF()));
        }
    }

    @Inject(method = "alignWithEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", shift = At.Shift.AFTER))
    private void academy$alignReplayCamera(float partialTick, CallbackInfo ci) {
        var camera = (Camera) (Object) this;
        var entity = camera.entity();
        if (entity == null || !TemporalAnimationHistory.playing(entity)) return;
        float frame = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var anchor = TemporalReplayClient.interpolatedAnchor(entity, frame);
        float height = TemporalAnimationHistory.eyeHeight(entity, frame, Mth.lerp(partialTick, eyeHeightOld, eyeHeight));
        camera.setPosition((anchor == null ? entity.position() : anchor.position()).add(0, height, 0));
        if (anchor == null) return;

        setRotation(camera.yRot() + Mth.wrapDegrees(anchor.yaw() - entity.getViewYRot(partialTick)),
                camera.xRot() + anchor.pitch() - entity.getViewXRot(partialTick), camera.getRoll());
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void academy$sampleReplayCamera(CameraRenderState renderState, DeltaTracker tracker, CallbackInfo ci) {
        float partialTick = tracker.getGameTimeDeltaPartialTick(false);
        if (!TemporalReplayClient.active()) return;
        var entity = ((Camera) (Object) this).entity();
        if (entity != null) {
            TemporalAnimationHistory.camera(entity, renderState.entityRenderState,
                    Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false),
                    Mth.lerp(partialTick, eyeHeightOld, eyeHeight));
        }
    }

    @Shadow
    private float depthFar;
    @Inject(method = "update", at = @At("TAIL"))
    private void academy$applySkyStrikeShake(DeltaTracker deltaTracker, CallbackInfo ci) {
        var offset = CameraShakeManager.sample();
        var castImpulse = org.academy.internal.client.animation.SkillCastCameraImpulse.sample();
        if (offset.isZero() && castImpulse.isZero()) return;
        var camera = (Camera) (Object) this;
        camera.setRotation(camera.yRot() + offset.yaw() + castImpulse.rollDeg() * 0.35f,
                Mth.clamp(camera.xRot() + offset.pitch() + castImpulse.pitchDeg(), -90.0f, 90.0f));
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void academy$alignWithAbilityDeveloperPod(DeltaTracker deltaTracker, CallbackInfo ci) {
        var camera = (Camera) (Object) this;
        if (camera.entity() == null) return;
        var adjustment = AbilityDeveloperSleepClient.cameraAdjustment(
                camera,
                deltaTracker.getGameTimeDeltaPartialTick(false)
        );
        if (adjustment == null) return;
        ((Camera) (Object) this).setPosition(adjustment.position());
        ((Camera) (Object) this).setRotation(camera.yRot(), camera.xRot() + adjustment.pitchOffset());
    }

    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V", shift = At.Shift.AFTER))
    private void academy$applyChunkLeapGodView(DeltaTracker deltaTracker, CallbackInfo ci) {
        if (!ChunkLeapGodView.shouldOverrideCamera()) return;
        depthFar = Math.max(depthFar, (float) ChunkLeapGodView.farExtra());
        ((Camera) (Object) this).setPosition(ChunkLeapGodView.cameraPosition());
        ((Camera) (Object) this).setRotation(ChunkLeapGodView.cameraYaw(), ChunkLeapGodView.cameraPitch());
    }

    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void academy$ignoreDetachedViewCollision(
            float cameraDist,
            CallbackInfoReturnable<Float> cir
    ) {
        if (ChunkLeapGodView.shouldOverrideCamera()) {
            cir.setReturnValue(cameraDist);
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void academy$disableDetachedViewOcclusion(
            CameraRenderState cameraState,
            DeltaTracker deltaTracker,
            CallbackInfo ci
    ) {
        if (ChunkLeapGodView.shouldOverrideCamera()) {
            cameraState.smartCull = false;
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void academy$stabilizeAbilityDeveloperView(
            CameraRenderState cameraState,
            DeltaTracker deltaTracker,
            CallbackInfo ci
    ) {
        AbilityDeveloperSleepClient.stabilizeCamera((Camera) (Object) this, cameraState);
    }
}
