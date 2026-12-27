package org.academy.api.client.render.state;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

public final class CameraRenderState {
    public Vec3 pos = Vec3.ZERO;
    public Quaternionf orientation = new Quaternionf();
    public Matrix4f projectionMatrix = new Matrix4f();
    public Matrix4f viewRotationMatrix = new Matrix4f();
    public float xRot;
    public float yRot;
    public float hudFov;
    public float depthFar;
    public float partialTick;
    public float cameraEntityPartialTicks;
    public boolean isPanoramicMode;
    public boolean smartCull;
    public @Nullable Entity entity;
    public final CameraEntityRenderState entityRenderState = new CameraEntityRenderState();

    public static final class CameraEntityRenderState {
        public boolean isSleeping;
        public float backwardsInterpolatedWalkDistance;
        public float bob;
        public float hurtTime;
        public float hurtDuration;
        public float hurtDir;
        public boolean preventFlinch;
        public float eyeHeight;
    }

    public static CameraRenderState current() {
        return from(Minecraft.getInstance().gameRenderer.getMainCamera());
    }

    public static CameraRenderState from(Camera camera) {
        var state = new CameraRenderState();
        var minecraft = Minecraft.getInstance();
        state.pos = camera.getPosition();
        state.orientation.set(camera.rotation());
        state.viewRotationMatrix.rotation(new Quaternionf(state.orientation).conjugate());
        state.projectionMatrix.set(RenderSystem.getProjectionMatrix());
        state.hudFov = minecraft.options.fov().get();
        state.depthFar = minecraft.gameRenderer.getDepthFar();
        state.xRot = camera.getXRot();
        state.yRot = camera.getYRot();
        state.partialTick = camera.getPartialTickTime();
        state.cameraEntityPartialTicks = state.partialTick;
        state.entity = camera.getEntity();
        state.isPanoramicMode = minecraft.gameRenderer.isPanoramicMode();
        state.smartCull = minecraft.smartCull;
        if (state.entity instanceof LivingEntity living) {
            var view = state.entityRenderState;
            view.isSleeping = living.isSleeping();
            view.eyeHeight = living.getEyeHeight();
            view.hurtTime = living.hurtTime - state.partialTick;
            view.hurtDuration = living.hurtDuration;
            view.hurtDir = living.getHurtDir();
            if (living instanceof AbstractClientPlayer player) {
                view.backwardsInterpolatedWalkDistance = -(player.walkDist + (player.walkDist - player.walkDistO) * state.partialTick);
                view.bob = Mth.lerp(state.partialTick, player.oBob, player.bob);
            }
        }
        return state;
    }
}
