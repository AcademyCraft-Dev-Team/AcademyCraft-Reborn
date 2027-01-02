package org.academy.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.animation.AbilityDeveloperSleepClient;
import org.academy.internal.client.animation.SkillCastCameraImpulse;
import org.academy.internal.client.render.camera.CameraShakeManager;
import org.academy.internal.client.time.ProtectedView;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalReplayClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow
    private float eyeHeight;
    @Shadow
    private float eyeHeightOld;
    @Shadow
    private boolean detached;
    @Shadow
    private float depthFar;

    @Shadow
    protected abstract void setRotation(float yaw, float pitch, float roll);

    @Shadow
    protected abstract void move(float forwards, float up, float right);

    @Shadow
    private float getMaxZoom(float distance) {
        throw new AssertionError();
    }

    @Inject(method = {"setPosition", "setRotation", "move", "setEntity"}, at = @At("HEAD"), cancellable = true)
    private void academy$guardCameraMutation(CallbackInfo ci) {
        if (TemporalClientRuntime.useMixinInput()
                && TemporalClientRuntime.shouldBlockCameraMutation(Camera.class.cast(this))) ci.cancel();
    }

    @Inject(method = "isDetached", at = @At("RETURN"), cancellable = true)
    private void academy$guardCameraMode(CallbackInfoReturnable<Boolean> cir) {
        if (!TemporalClientRuntime.useMixinInput()
                || !TemporalClientRuntime.protectsCamera(Camera.class.cast(this))) return;
        var minecraft = Minecraft.getInstance();
        if (minecraft.gameRenderer.mainCamera() == (Object) this) {
            cir.setReturnValue(!minecraft.options.getCameraType().isFirstPerson());
        }
    }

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
        if ((Object) this instanceof ClientAddonHooks.CameraOverrides addon) addon.academy$applyAddonView();
        academy$applyGodView();
        academy$shake();
        academy$applyPod(Minecraft.getInstance().getDeltaTracker());
    }

    @Unique
    private void academy$alignPlayer(float phase) {
        var camera = Camera.class.cast(this);
        var entity = camera.entity();
        if (entity == null) return;
        setRotation(entity.getViewYRot(phase), entity.getViewXRot(phase), 0);
        camera.setPosition(ProtectedView.eye(entity, phase, Mth.lerp(phase, eyeHeightOld, eyeHeight)));
        academy$applyReplay(phase);
        var mode = Minecraft.getInstance().options.getCameraType();
        detached = !mode.isFirstPerson();
        if (detached) {
            if (mode.isMirrored()) setRotation(camera.yRot() + 180.0F, -camera.xRot(), -camera.getRoll());
            float distance = ProtectedView.distance(entity);
            move(academy$skipCollision() ? -distance : -getMaxZoom(distance), 0, 0);
        } else if (entity instanceof LivingEntity living && living.isSleeping()) {
            var direction = living.getBedOrientation();
            setRotation(direction == null ? 0 : direction.toYRot() - 180.0F, 0, 0);
            move(0, 0.15F, 0);
        }
    }

    @Unique
    private boolean academy$skipCollision() {
        return ChunkLeapGodView.shouldOverrideCamera()
                || (Object) this instanceof ClientAddonHooks.CameraOverrides addon && addon.academy$ignoreViewCollision();
    }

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
        camera.setPosition((anchor == null ? entity.position() : anchor.position()).add(0, height, 0));
        if (anchor == null) return;

        setRotation(camera.yRot() + Mth.wrapDegrees(anchor.yaw() - entity.getViewYRot(partialTick)),
                camera.xRot() + anchor.pitch() - entity.getViewXRot(partialTick), camera.getRoll());
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void academy$sampleReplayCamera(CameraRenderState renderState, DeltaTracker tracker, CallbackInfo ignoredCi) {
        academy$finishProtected(renderState, tracker);
    }

    @Unique
    private void academy$finishProtected(CameraRenderState renderState, DeltaTracker tracker) {
        if (academy$skipCollision()) renderState.smartCull = false;
        AbilityDeveloperSleepClient.stabilizeCamera(Camera.class.cast(this), renderState);
        float partialTick = tracker.getGameTimeDeltaPartialTick(false);
        if (!TemporalReplayClient.active()) return;
        var entity = Camera.class.cast(this).entity();
        if (entity != null) {
            TemporalAnimationHistory.camera(entity, renderState.entityRenderState,
                    Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false),
                    Mth.lerp(partialTick, eyeHeightOld, eyeHeight));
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
        camera.setRotation(camera.yRot() + offset.yaw() + castImpulse.rollDeg() * 0.35f,
                Math.clamp(camera.xRot() + offset.pitch() + castImpulse.pitchDeg(), -90.0f, 90.0f));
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
        Camera.class.cast(this).setPosition(adjustment.position());
        Camera.class.cast(this).setRotation(adjustment.yaw(), camera.xRot() + adjustment.pitchOffset());
    }

    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V", shift = At.Shift.AFTER))
    private void academy$applyChunkLeapGodView(DeltaTracker ignoredDeltaTracker, CallbackInfo ignoredCi) {
        academy$applyGodView();
    }

    @Unique
    private void academy$applyGodView() {
        if (!ChunkLeapGodView.shouldOverrideCamera()) return;
        depthFar = Math.max(depthFar, (float) ChunkLeapGodView.farExtra());
        Camera.class.cast(this).setPosition(ChunkLeapGodView.cameraPosition());
        Camera.class.cast(this).setRotation(ChunkLeapGodView.cameraYaw(), ChunkLeapGodView.cameraPitch());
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

}
