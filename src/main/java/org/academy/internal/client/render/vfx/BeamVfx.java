package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.vfx.Vfx;
import org.academy.api.client.render.vfx.VfxFrameContext;
import org.academy.api.client.render.vfx.VfxSink;
import org.academy.api.common.vfx.SkillVfxState;
import org.academy.internal.client.animation.MotionCurves;
import org.academy.internal.client.renderer.entity.ReflectedBeamVisualGeometry;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;

public final class BeamVfx implements Vfx {
    private static final double DIRECTION_EPSILON_SQUARED = 1.0e-12;

    private final HighSpeedElectronBeam beam;
    private final BeamMotion motion = new BeamMotion();
    private float seconds;
    private boolean expired;

    public BeamVfx(HighSpeedElectronBeam beam) {
        this.beam = beam;
    }

    record BeamPose(Vec3 origin, Vec3 direction, Vec3 right) {
        private static final Vec3 WORLD_UP = new Vec3(0.0, 1.0, 0.0);

        static BeamPose at(Vec3 origin, float pitch, float yaw) {
            var right = Vec3.directionFromRotation(0, yaw).cross(WORLD_UP).normalize();
            return new BeamPose(origin, Vec3.directionFromRotation(pitch, yaw), right);
        }

        static BeamPose view(Entity owner, VfxFrameContext camera, float partialTick) {
            var mc = Minecraft.getInstance();
            if (owner == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
                var view = mc.gameRenderer.mainCamera();
                return at(camera.cameraPosition(), view.xRot(), view.yRot());
            }
            return at(owner.getEyePosition(partialTick), owner.getViewXRot(partialTick), owner.getViewYRot(partialTick));
        }

        BeamPose mounted(SkillVfxState.BeamAnchor anchor) {
            var center = origin.add(0, -anchor.drop(), 0).add(direction.scale(anchor.forward()));
            var offset = right.scale(anchor.side());
            var axis = anchor.side() == 0 ? direction
                    : direction.scale(anchor.focusDistance()).subtract(offset).normalize();
            return new BeamPose(center.add(offset), axis, right);
        }

        Vec3 muzzle(float visualOffset) {
            return visualOffset == 0 ? origin : origin.add(right.scale(visualOffset));
        }

        Vec3 end(float length) {
            return origin.add(direction.scale(length));
        }
    }

    static final class BeamMotion {
        private static final float RELEASE_SECONDS = 0.09f;
        private Vec3 previous = Vec3.ZERO;
        private Vec3 position = Vec3.ZERO;
        private Vec3 velocity = Vec3.ZERO;
        private Vec3 visible = Vec3.ZERO;
        private float lastAge = -1;

        Vec3 follow(Vec3 target, float age, Mode mode) {
            double dt = age - lastAge;
            if (lastAge < 0 || dt < 0 || dt > 0.15 || target.distanceToSqr(previous) > 25) {
                previous = position = visible = target;
                velocity = Vec3.ZERO;
                lastAge = age;
                return target;
            }
            if (dt == 0) return visible;

            double omega = mode.frequency;
            double decay = Math.exp(-omega * dt);
            var travel = target.subtract(previous).scale(1 / dt);
            var lag = travel.scale(2 / omega);
            var error = position.subtract(previous).add(lag);
            var relativeVelocity = velocity.subtract(travel);
            var impulse = relativeVelocity.add(error.scale(omega));
            var offset = error.add(impulse.scale(dt)).scale(decay).subtract(lag);
            position = target.add(offset);
            velocity = travel.add(relativeVelocity.subtract(impulse.scale(omega * dt)).scale(decay));
            previous = target;
            lastAge = age;

            var trail = offset.scale(mode.inertia);
            visible = target.add(trail.scale(1 / Math.sqrt(1 + trail.lengthSqr() / (mode.limit * mode.limit))));
            return visible;
        }

        Vec3 release(Vec3 origin, float age) {
            var elapsed = age - lastAge;
            if (lastAge < 0 || elapsed < 0 || elapsed >= RELEASE_SECONDS) return origin;
            var offset = visible.subtract(origin);
            if (offset.lengthSqr() > 1) return origin;
            var weight = 1 - MotionCurves.smoothStep(elapsed / RELEASE_SECONDS);
            return origin.add(offset.scale(weight * 0.3 / Math.max(0.3, offset.length())));
        }

        enum Mode {
            HAND(40, 0.23, 0.055),
            ORBIT(27, 0.36, 0.18),
            CHARGE(22, 1.0, 0.30);

            final double frequency;
            final double inertia;
            final double limit;

            Mode(double frequency, double inertia, double limit) {
                this.frequency = frequency;
                this.inertia = inertia;
                this.limit = limit;
            }
        }
    }

    void expire() {
        expired = true;
    }

    static void pushSegment(
            VfxFrameContext ctx,
            VfxSink sink,
            Vec3 start,
            Vec3 end,
            float progress,
            boolean isCharging,
            float widthScale,
            float ballScale
    ) {
        if (!VfxVisibility.segment(ctx.camera(), start, end, Math.max(2f, widthScale * 0.5f))) return;
        var direction = end.subtract(start);
        var length = direction.length();
        var yRot = 0.0f;
        var xRot = 0.0f;
        if (direction.lengthSqr() > DIRECTION_EPSILON_SQUARED && Double.isFinite(length)) {
            var horizontalLength = Mth.sqrt((float) (direction.x * direction.x + direction.z * direction.z));
            yRot = (float) (Mth.atan2(-direction.x, direction.z)) * Mth.RAD_TO_DEG;
            xRot = (float) (Mth.atan2(-direction.y, horizontalLength)) * Mth.RAD_TO_DEG;
        } else {
            length = 0.0;
        }

        var safeLength = (float) Math.max(0.0, length);
        sink.push(new BeamCoreData(
                start, yRot, xRot, safeLength, progress, isCharging, widthScale, ballScale
        ));
        sink.push(new BeamGlowData(
                start, yRot, xRot, safeLength, progress, isCharging, widthScale, ballScale
        ));
    }

    @Override
    public void sample(VfxFrameContext ctx, VfxSink sink) {
        if (beam.isRemoved() || !beam.isAlive()) {
            expired = true;
            return;
        }

        sink = TemporalEffectHistory.sink(sink, beam, beam.position());
        if (sink == null) return;
        boolean isCharging;
        float progress;
        if (beam.isContinuous()) {
            isCharging = false;
            progress = 1.0f;
        } else if (!beam.hasFired()) {
            isCharging = true;
            progress = beam.isHeldCharge() && beam.getAttackDelayTicks() == 0
                    ? 1.0f
                    : (beam.currentChargerTicks + ctx.partialTick())
                    / Math.max(1.0f, beam.getAttackDelayTicks());
        } else {
            isCharging = false;
            progress = (beam.currentRayLifeTicks - ctx.partialTick()) / HighSpeedElectronBeam.MAX_RAY_LIFE_TICKS;
        }
        progress = Mth.clamp(progress, 0.0f, 1.0f);

        if (ctx.dt() > 0 && Float.isFinite(ctx.dt()) && !Minecraft.getInstance().isPaused()) {
            seconds += ctx.dt() / 20f;
        }
        var visualSideOffset = Float.isFinite(beam.getVisualSideOffset()) ? beam.getVisualSideOffset() : 0;
        var snapshot = BeamPose.at(beam.position(), beam.getXRot(), beam.getYRot());
        var aim = snapshot;
        var visualStart = snapshot.muzzle(visualSideOffset);
        var anchor = beam.getVisualAnchor().orElse(null);
        var attachment = beam.getAttachment();
        if (anchor != null && beam.isContinuous()) {
            var owner = beam.level().getEntity(anchor.owner());
            if (owner != null && owner.isAlive()) {
                var hand = BeamPose.view(owner, ctx, ctx.partialTick()).mounted(anchor);
                visualStart = motion.follow(hand.muzzle(visualSideOffset), seconds, BeamMotion.Mode.HAND);
                if (!beam.isReflectionActive()) aim = hand;
            }
        } else if (attachment != null && isCharging && beam.isHeldCharge()) {
            var owner = beam.level().getEntity(attachment.ownerEntityId());
            if (owner != null && owner.isAlive()) {
                var view = BeamPose.view(owner, ctx, ctx.partialTick());
                var target = attachment.origin(view.origin(), view.direction(), view.right());
                visualStart = motion.follow(target, seconds, BeamMotion.Mode.ORBIT);
                aim = new BeamPose(target, view.direction(), view.right());
            }
        } else if (isCharging) {
            visualStart = motion.follow(visualStart, seconds, BeamMotion.Mode.CHARGE);
        } else if (!beam.isContinuous()) {
            visualStart = motion.release(visualStart, seconds);
        }

        var originalLength = ReflectedBeamVisualGeometry.safeLength(beam.getBeamLength());
        var visualEnd = aim.end(originalLength);
        var widthScale = Float.isFinite(beam.getBeamScale()) ? Math.max(0.0f, beam.getBeamScale()) : 0.0f;
        if (!beam.isReflectionActive()) {
            pushSegment(ctx, sink, visualStart, visualEnd, progress, isCharging, widthScale, 1.0f);
            return;
        }

        var reflectedLength = Mth.clamp(beam.getReflectionDistance(), 0.0f, originalLength);
        var reflectionPoint = snapshot.end(reflectedLength);
        var returnEnd = ReflectedBeamVisualGeometry.directionalEnd(
                reflectionPoint,
                beam.getReflectionReturnDirection(),
                beam.getReflectionReturnLength()
        );
        pushSegment(ctx, sink, visualStart, reflectionPoint, progress, isCharging, widthScale, 1.0f);
        pushSegment(ctx, sink, reflectionPoint, returnEnd, progress, false, widthScale * 0.9f, 0.8f);
    }

    @Override
    public boolean isAlive() {
        return !expired;
    }
}
