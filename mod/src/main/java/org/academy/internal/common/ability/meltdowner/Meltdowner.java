package org.academy.internal.common.ability.meltdowner;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.academy.AcademyCraft;
import org.academy.AcademyVisualServices;
import org.academy.api.client.animation.MotionCurves;
import org.academy.api.client.render.vfxgraph.instance.EffectInstanceGeometrySource;
import org.academy.api.client.render.vfxgraph.instance.InstanceGeometryFrame;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.VertexUtil;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.development.AbilityDevelopmentProfiles;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.client.ability.SkillVfxStates;
import org.academy.internal.client.renderer.entity.ReflectedBeamVisualGeometry;
import org.academy.internal.common.network.SkillVfxState;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.BufferUtils;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class Meltdowner extends AbilityCategory {
    private static final int RADIATION_TICKS = 200;

    public Meltdowner() {
        super(0.1F, AbilityDevelopmentProfiles.MELTDOWNER);
    }

    public void onDamageCompleted(LivingEntity target, DamageContainer hit, float healthDamage) {
        if (!(hit.getSource() instanceof SkillDamageSource source)
                || source.getSkill().getCategory() != this
                || !(healthDamage > 0.0f)) return;
        applyRadiation(target);
    }

    public void applyRadiation(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel) || !target.isAlive()) return;
        for (var effect : List.of(MobEffects.CONFUSION, MobEffects.MOVEMENT_SLOWDOWN,
                MobEffects.DIG_SLOWDOWN, MobEffects.WEAKNESS)) {
            target.addEffect(new MobEffectInstance(effect, RADIATION_TICKS, 0));
        }
    }

    @Override
    public Optional<ResourceKey<DamageType>> getDefaultDamageType() {
        return Optional.of(DamageTypes.MELT_DAMAGE);
    }

    @Override
    public ResourceLocation getIcon() {
        return R.textures.ability.meltdowner.icon;
    }

    @Override
    public String getDisplayName() {
        return "Meltdowner";
    }

    public static final class Client {
        private static final Map<Long, BeamReplica> BEAM_REPLICAS = new HashMap<>();

        private Client() {
        }

        public static void registerBeamSession() {
            SkillVfxStates.registerSession(new SkillVfxStates.Session() {
                @Override
                public void accept(long id, SkillVfxState state, long tick) {
                    if (state instanceof SkillVfxState.Beam beam) acceptBeam(id, beam, tick);
                    else if (state instanceof SkillVfxState.End end) endBeam(id, end, tick);
                }

                @Override
                public void tick(long tick) {
                    var iterator = BEAM_REPLICAS.entrySet().iterator();
                    while (iterator.hasNext()) {
                        var entry = iterator.next();
                        var replica = entry.getValue();
                        if (replica.snapshot.expired(tick)) {
                            replica.release();
                        } else if (replica.apply(tick)) {
                            continue;
                        }
                        iterator.remove();
                    }
                }

                @Override
                public void reset() {
                    BEAM_REPLICAS.values().forEach(BeamReplica::release);
                    BEAM_REPLICAS.clear();
                }
            });
        }

        private static void acceptBeam(long id, SkillVfxState.Beam state, long tick) {
            var level = Minecraft.getInstance().level;
            if (level == null) return;
            var existing = BEAM_REPLICAS.get(id);
            if (existing == null) {
                var mirror = new HighSpeedElectronBeam(EntityTypes.HIGH_SPEED_ELECTRON_BEAM.get(), level);
                var replica = new BeamReplica(mirror, state, tick);
                BEAM_REPLICAS.put(id, replica);
                replica.apply(tick);
                replica.vfx.start();
                return;
            }
            existing.snapshot = existing.snapshot.update(state, tick);
            existing.endingAt = Long.MAX_VALUE;
            existing.apply(tick);
        }

        private static void endBeam(long id, SkillVfxState.End end, long tick) {
            var replica = BEAM_REPLICAS.get(id);
            if (replica == null) return;
            var beam = replica.entity;
            if (!end.hidden() && beam.hasFired() && !beam.isContinuous()) {
                replica.endingAt = tick + Math.max(3, beam.currentRayLifeTicks);
                return;
            }
            BEAM_REPLICAS.remove(id);
            replica.release();
        }

        private static final class BeamReplica {
            final HighSpeedElectronBeam entity;
            final ElectronBeamGraphVfx vfx;
            SkillVfxStates.Snapshot<SkillVfxState.Beam> snapshot;
            long endingAt = Long.MAX_VALUE;

            BeamReplica(HighSpeedElectronBeam entity, SkillVfxState.Beam state, long now) {
                this.entity = entity;
                this.vfx = new ElectronBeamGraphVfx(entity);
                snapshot = new SkillVfxStates.Snapshot<>(state, now);
            }

            boolean apply(long now) {
                if (endingAt != Long.MAX_VALUE && now >= endingAt) {
                    release();
                    return false;
                }
                entity.applyVisualSnapshot(snapshot.state(), snapshot.elapsed(now));
                if (now < snapshot.fireVisibleUntil()) {
                    entity.currentRayLifeTicks = Math.max(3, entity.currentRayLifeTicks);
                }
                return true;
            }

            void release() {
                vfx.expire();
            }
        }

        record BeamPose(Vec3 origin, Vec3 direction, Vec3 right) {
            private static final Vec3 WORLD_UP = new Vec3(0.0, 1.0, 0.0);

            static BeamPose at(Vec3 origin, float pitch, float yaw) {
                var right = Vec3.directionFromRotation(0, yaw).cross(WORLD_UP).normalize();
                return new BeamPose(origin, Vec3.directionFromRotation(pitch, yaw), right);
            }

            static BeamPose view(Entity owner, GraphCamera camera, float partialTick) {
                var mc = Minecraft.getInstance();
                if (owner == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
                    var view = mc.gameRenderer.getMainCamera();
                    return at(camera.worldPosition(), view.getXRot(), view.getYRot());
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

        public static final class ElectronBeamGraphVfx {
            private static final double DIRECTION_EPSILON_SQUARED = 1.0e-12;
            private static final float SHAFT_RADIUS_SCALE = 0.25f;
            private static final float BALL_RADIUS_SCALE = 0.185f;
            private static final float RETURN_WIDTH_SCALE = 0.9f;
            private static final float RETURN_BALL_SCALE = 0.8f;
            private static final float CULLING_MARGIN = 14.0f;
            private static final float MINIMUM_FAR_PLANE = 384.0f;
            private static final float RAY_DECAY_TICKS = HighSpeedElectronBeam.MAX_RAY_LIFE_TICKS - 1.0f;
            private static final float TICKS_PER_SECOND = 20.0f;
            private static final ResourceLocation SHAFT_ASSET = AcademyCraft.academy("vfxgraph/electron_beam");
            private static final ResourceLocation MUZZLE_ASSET = AcademyCraft.academy("vfxgraph/electron_beam_muzzle");

            private final HighSpeedElectronBeam beam;
            private final BeamInstanceGeometry shaft;
            private final BeamInstanceGeometry muzzle;
            private final BeamMotion motion = new BeamMotion();
            private long sampledFrame = Long.MIN_VALUE;
            private @Nullable ActiveEffect shaftEffect;
            private @Nullable ActiveEffect muzzleEffect;
            private float peakAge = -1.0f;
            private boolean expired;

            public ElectronBeamGraphVfx(HighSpeedElectronBeam beam) {
                this.beam = beam;
                this.shaft = new BeamInstanceGeometry(BeamInstanceGeometry.Kind.SHAFT);
                this.muzzle = new BeamInstanceGeometry(BeamInstanceGeometry.Kind.BALL);
            }

            public static float shaftRadius(float progress, boolean isCharging, float widthScale) {
                return (isCharging ? 0.0f : progress) * SHAFT_RADIUS_SCALE * widthScale;
            }

            public static float ballRadius(float progress) {
                return progress * BALL_RADIUS_SCALE;
            }

            public static float beamProgress(float ageTicks, float chargeTicks, float peakAge, boolean continuous) {
                if (continuous) return 1.0f;
                var charge = Math.max(1.0f, chargeTicks);
                if (peakAge < 0.0f) {
                    return Mth.clamp(ageTicks / charge, 0.0f, 1.0f);
                }
                return Mth.clamp(1.0f - (ageTicks - peakAge) / RAY_DECAY_TICKS, 0.0f, 1.0f);
            }

            public static Quaternionf beamRotation(float xRot, float yRot) {
                return new Quaternionf()
                        .rotateY((90.0f - yRot) * Mth.DEG_TO_RAD)
                        .rotateZ((90.0f + xRot) * Mth.DEG_TO_RAD);
            }

            private static void poseSegment(BeamInstanceGeometry geometry, Vec3 start, Vec3 end, float width) {
                var length = end.subtract(start).length();
                geometry.add(rotationOf(start, end), start, width,
                        Double.isFinite(length) ? (float) Math.max(0.0, length) : 0.0f, width);
            }

            private static void poseBall(BeamInstanceGeometry geometry, Vec3 start, Vec3 end, float radius) {
                geometry.add(rotationOf(start, end), start, radius, radius, radius);
            }

            private static Quaternionf rotationOf(Vec3 start, Vec3 end) {
                var direction = end.subtract(start);
                if (!(direction.lengthSqr() > DIRECTION_EPSILON_SQUARED)) {
                    return beamRotation(0.0f, 0.0f);
                }
                var horizontal = Mth.sqrt((float) (direction.x * direction.x + direction.z * direction.z));
                return beamRotation(
                        (float) (Mth.atan2(-direction.y, horizontal) * Mth.RAD_TO_DEG),
                        (float) (Mth.atan2(-direction.x, direction.z) * Mth.RAD_TO_DEG)
                );
            }

            private static void setBounds(@Nullable ActiveEffect effect, Vec3 first, Vec3 second, float margin) {
                if (effect == null) return;
                var center = first.add(second).scale(0.5);
                var radius = (float) first.distanceTo(second) * 0.5f + margin;
                effect.setCullingSphere(center.toVector3f(), radius);
            }

            public void start() {
                if (shaftEffect != null || expired) return;
                shaftEffect = spawnSegment(SHAFT_ASSET, shaft);
                muzzleEffect = spawnSegment(MUZZLE_ASSET, muzzle);
            }

            private ActiveEffect spawnSegment(ResourceLocation asset, BeamInstanceGeometry geometry) {
                var effect = VfxGraphManager.INSTANCE.spawn(asset, new Vector3f());
                effect.bindInstanceGeometry(geometry);
                effect.bindFrame(this::sample);
                effect.setRenderDistance(256f);
                return effect;
            }

            public void expire() {
                expired = true;
                shaft.reset();
                muzzle.reset();
                if (shaftEffect != null) shaftEffect.stop();
                if (muzzleEffect != null) muzzleEffect.stop();
            }

            private boolean sample(ActiveEffect effect, GraphCamera camera, float partialTick) {
                if (expired) return false;
                if (beam.isRemoved() || !beam.isAlive()) {
                    expire();
                    return false;
                }

                var frame = AcademyVisualServices.frameNanos();
                if (frame == sampledFrame) return true;
                sampledFrame = frame;
                var seconds = effect.gameAgeSeconds();
                var age = seconds * TICKS_PER_SECOND;
                var chargeTicks = Math.max(1.0f, beam.getAttackDelayTicks());
                if (peakAge < 0.0f && beam.hasFired()) peakAge = age;
                var isCharging = !beam.isContinuous() && !beam.hasFired();
                var progress = beamProgress(age, chargeTicks, peakAge, beam.isContinuous());

                var snapshot = BeamPose.at(beam.position(), beam.getXRot(), beam.getYRot());
                var aim = snapshot;
                var visualStart = snapshot.muzzle(beam.getVisualSideOffset());
                var anchor = beam.getVisualAnchor().orElse(null);
                var attachment = beam.getAttachment();
                if (anchor != null && beam.isContinuous()) {
                    var owner = beam.level().getPlayerByUUID(anchor.owner());
                    if (owner != null && owner.isAlive()) {
                        var hand = BeamPose.view(owner, camera, partialTick).mounted(anchor);
                        visualStart = motion.follow(hand.muzzle(beam.getVisualSideOffset()), seconds, BeamMotion.Mode.HAND);
                        if (!beam.isReflectionActive()) aim = hand;
                    }
                } else if (attachment != null && isCharging && beam.isHeldCharge()) {
                    var owner = beam.level().getEntity(attachment.ownerEntityId());
                    if (owner != null && owner.isAlive()) {
                        var view = BeamPose.view(owner, camera, partialTick);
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
                var widthScale = Float.isFinite(beam.getBeamScale())
                        ? Math.max(0.0f, beam.getBeamScale())
                        : 0.0f;
                var visualEnd = aim.end(originalLength);
                var width = shaftRadius(progress, isCharging, widthScale);
                var radius = ballRadius(progress);
                var farthestEnd = visualEnd;
                var farthestLength = originalLength;

                shaft.reset();
                muzzle.reset();
                if (!beam.isReflectionActive()) {
                    poseSegment(shaft, visualStart, visualEnd, width);
                    poseBall(muzzle, visualStart, visualEnd, radius);
                } else {
                    var reflectedLength = Mth.clamp(beam.getReflectionDistance(), 0.0f, originalLength);
                    var reflectionPoint = snapshot.end(reflectedLength);
                    var returnEnd = ReflectedBeamVisualGeometry.directionalEnd(
                            reflectionPoint,
                            beam.getReflectionReturnDirection(),
                            beam.getReflectionReturnLength()
                    );
                    poseSegment(shaft, visualStart, reflectionPoint, width);
                    poseBall(muzzle, visualStart, reflectionPoint, radius);
                    poseSegment(shaft, reflectionPoint, returnEnd,
                            progress * SHAFT_RADIUS_SCALE * widthScale * RETURN_WIDTH_SCALE);
                    poseBall(muzzle, reflectionPoint, returnEnd, radius * RETURN_BALL_SCALE);
                    farthestEnd = returnEnd;
                    farthestLength = Math.max(originalLength,
                            (float) reflectionPoint.distanceTo(returnEnd));
                }

                var margin = CULLING_MARGIN * Math.max(1.0f, widthScale);
                setBounds(shaftEffect, visualStart, farthestEnd, margin);
                setBounds(muzzleEffect, visualStart, farthestEnd, margin);
                var farPlane = Math.max(MINIMUM_FAR_PLANE, farthestLength + 256.0f);
                if (shaftEffect != null) shaftEffect.setMinimumFarPlane(farPlane);
                if (muzzleEffect != null) muzzleEffect.setMinimumFarPlane(farPlane);
                return true;
            }

            public static final class BeamInstanceGeometry implements EffectInstanceGeometrySource {
                private static final int VERTEX_STRIDE = 5 * Float.BYTES;
                private static final int INSTANCE_STRIDE = 16 * Float.BYTES;
                private static final int MAX_INSTANCES = 2;
                private static final ByteBuffer SHAFT_VERTICES = buildShaftVertices();
                public static final int SHAFT_VERTEX_COUNT = SHAFT_VERTICES.capacity() / VERTEX_STRIDE;
                private static final ByteBuffer BALL_VERTICES = buildBallVertices();
                public static final int BALL_VERTEX_COUNT = BALL_VERTICES.capacity() / VERTEX_STRIDE;
                private static final Matrix4f MATRIX = new Matrix4f();
                private static final float[] SCRATCH = new float[16];
                private final Kind kind;
                private final ByteBuffer instances = BufferUtils
                        .createByteBuffer(MAX_INSTANCES * INSTANCE_STRIDE)
                        .order(ByteOrder.nativeOrder());
                private int instanceCount;
                private Vec3 origin = Vec3.ZERO;
                public BeamInstanceGeometry(Kind kind) {
                    this.kind = kind;
                }

                private static ByteBuffer buildShaftVertices() {
                    var source = VertexUtil.Cylinder.getCylinderVertexBuffer(0.0f, 1.0f, 0.5f, 16, false);
                    var buffer = BufferUtils.createByteBuffer(source.length * VERTEX_STRIDE)
                            .order(ByteOrder.nativeOrder());
                    for (var vertex : source) {
                        buffer.putFloat(vertex[0]).putFloat(vertex[1]).putFloat(vertex[2])
                                .putFloat(vertex[3]).putFloat(vertex[4]);
                    }
                    return buffer.flip();
                }

                private static ByteBuffer buildBallVertices() {
                    var source = VertexUtil.Ball.getIcosphereVertexBuffer(1.0f, 2, true);
                    var buffer = BufferUtils.createByteBuffer(source.length * VERTEX_STRIDE)
                            .order(ByteOrder.nativeOrder());
                    for (var vertex : source) {
                        buffer.putFloat(vertex[0]).putFloat(vertex[1]).putFloat(vertex[2])
                                .putFloat(0.5f).putFloat(0.5f);
                    }
                    return buffer.flip();
                }

                public void reset() {
                    instanceCount = 0;
                }

                public void add(Quaternionf rotation, Vec3 position, float x, float y, float z) {
                    if (instanceCount >= MAX_INSTANCES) return;
                    if (instanceCount == 0) origin = position;
                    MATRIX.translation(position.subtract(origin).toVector3f())
                            .rotate(rotation)
                            .scale(x, y, z)
                            .get(SCRATCH, 0);
                    instances.limit(instances.capacity());
                    instances.position(instanceCount * INSTANCE_STRIDE);
                    for (var value : SCRATCH) instances.putFloat(value);
                    instanceCount++;
                }

                @Override
                public @Nullable InstanceGeometryFrame sample(float timeSeconds) {
                    if (instanceCount == 0) return null;
                    var vertices = kind == Kind.SHAFT ? SHAFT_VERTICES : BALL_VERTICES;
                    var vertexCount = kind == Kind.SHAFT ? SHAFT_VERTEX_COUNT : BALL_VERTEX_COUNT;
                    instances.position(0);
                    instances.limit(instanceCount * INSTANCE_STRIDE);
                    return new InstanceGeometryFrame(vertices, vertexCount, instances, instanceCount, origin);
                }

                public enum Kind {
                    SHAFT,
                    BALL
                }
            }
        }
    }
}
