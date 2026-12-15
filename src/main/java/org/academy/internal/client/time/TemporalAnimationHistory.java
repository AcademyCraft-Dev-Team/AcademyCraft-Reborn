package org.academy.internal.client.time;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.SwingAnimationType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.client.animation.SkillCastAnimationClient.FirstPersonSnapshot;
import org.academy.internal.client.animation.TemporalAvatarPose;
import org.academy.internal.client.render.vfx.WingVfx.MeshFrame;
import org.academy.internal.client.renderer.entity.MisakaSisterRenderer;
import org.academy.internal.client.renderer.entity.RelaySatelliteRenderer;
import org.academy.internal.client.time.TemporalReplayClient.Track;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.RelaySatelliteEntity;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Render-only history for the active client level. Never retain an entity, item stack or render state. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TemporalAnimationHistory {
    private static final int MAX_ACTORS = 256;
    private static final Map<UUID, History> ACTORS = new HashMap<>();
    private static @Nullable UUID session;
    private static long oldestTick;

    private TemporalAnimationHistory() {}

    public static void forget(UUID id) {
        if (!id.equals(session)) return;
        session = null;
        ACTORS.clear();
    }

    public static void branch(UUID id, long tick) {
        if (id.equals(session)) ACTORS.values().removeIf(history -> !history.branch(tick));
    }

    public static boolean playing(Entity entity) {
        if (!TemporalReplayClient.active()) return false;
        var track = TemporalReplayClient.track(entity);
        return track != null && track.playing();
    }

    static void leave(Entity entity) {
        if (session == null) return;
        var history = ACTORS.get(entity.getUUID());
        if (history == null) return;
        var track = TemporalReplayClient.track(entity);
        if (track != null && track.id().equals(session) && track.world()
                && entity instanceof Mob mob && mob.isDeadOrDying()) {
            // Retain only the snapshots and the registry type, never the discarded actor or level.
            history.awaiting = entity.getType();
        } else {
            ACTORS.remove(entity.getUUID());
        }
    }

    static void anchored(Entity entity) {
        if (session == null || !entity.isAlive()) return;
        var history = ACTORS.get(entity.getUUID());
        if (history == null || history.awaiting != entity.getType()) return;
        var track = TemporalReplayClient.track(entity);
        if (track != null && track.id().equals(session) && track.world() && track.playing()) {
            history.awaiting = null;
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!TemporalReplayClient.active()) return;
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level == null || client.isPaused()) return;
        var current = session == null ? null : TemporalReplayClient.get(session);
        // Losing eligibility breaks continuity, even for a single tick of immunity.
        ACTORS.entrySet().removeIf(entry -> {
            var history = entry.getValue();
            if (current == null || history.newest < current.firstTick()) return true;
            var entity = level.getEntity(entry.getKey());
            if (entity == null) return history.awaiting == null;
            if (TemporalReplayClient.track(entity) != current) return true;
            if (history.awaiting != null) return !current.playing() || entity.getType() != history.awaiting;
            return !entity.isAlive() && !(current.world() && entity instanceof Mob mob && mob.isDeadOrDying());
        });
        if (current != null && current.playing()) return;
        // Include offscreen entities and the local player, whose body need not be rendered.
        for (var entity : level.entitiesForRendering()) {
            var track = TemporalReplayClient.track(entity);
            if (track != null && !track.playing()) record(entity, track);
        }
    }

    private static @Nullable Frame record(Entity entity, Track track) {
        if (!entity.isAlive()) return null;
        if (!track.id().equals(session)) {
            ACTORS.clear();
            session = track.id();
            oldestTick = track.firstTick();
        } else if (oldestTick != track.firstTick()) {
            oldestTick = track.firstTick();
            ACTORS.values().removeIf(history -> history.newest < oldestTick);
        }
        var actor = entity.getUUID();
        var history = ACTORS.get(actor);
        if (history == null || history.awaiting != null) {
            if (history == null && ACTORS.size() >= MAX_ACTORS) return null;
            history = new History();
            ACTORS.put(actor, history);
        }
        var frame = history.at(track.tick());
        if (frame == null) {
            frame = new Frame(track.tick());
            frame.capture(entity);
            history.store(frame);
        }
        return frame;
    }

    private static @Nullable Sample sample(Entity entity, Track track, float partialTick) {
        if (!track.id().equals(session) || !entity.isAlive()) return null;
        var history = ACTORS.get(entity.getUUID());
        return history == null || history.awaiting != null ? null : history.sample(track.time(partialTick), track.firstTick());
    }

    public static double sampleAge(Entity entity, float frame, double fallback) {
        if (!TemporalReplayClient.active()) return fallback;
        var track = TemporalReplayClient.track(entity);
        if (track == null || !track.playing()) return fallback;
        var sample = sample(entity, track, frame);
        return sample == null ? fallback : sample.age();
    }

    public static MeshFrame meshWings(LivingEntity actor, float partialTick) {
        var track = TemporalReplayClient.track(actor);
        if (track == null) return MeshFrame.capture(actor);
        if (track.playing()) {
            var sample = sample(actor, track, partialTick);
            var wings = sample == null ? null : sample.meshWings();
            return wings == null ? MeshFrame.capture(actor) : wings;
        }
        // Sweeps can arrive in a packet after the client tick's offscreen capture.
        var frame = record(actor, track);
        var wings = MeshFrame.capture(actor);
        if (frame != null) frame.meshWings = wings;
        return wings;
    }

    public static void camera(Entity entity, CameraEntityRenderState state, float partialTick, float eyeHeight) {
        var track = TemporalReplayClient.track(entity);
        if (track == null) return;
        if (!track.playing()) {
            var frame = record(entity, track);
            if (frame != null) frame.camera = CameraPose.capture(state, eyeHeight);
            return;
        }
        var sample = sample(entity, track, partialTick);
        var camera = sample == null ? null : sample.camera();
        if (camera != null) camera.apply(state);
    }

    public static float eyeHeight(Entity entity, float partialTick, float fallback) {
        var track = TemporalReplayClient.track(entity);
        if (track == null || !track.playing()) return fallback;
        var sample = sample(entity, track, partialTick);
        var camera = sample == null ? null : sample.camera();
        return camera == null ? fallback : camera.eyeHeight;
    }

    public static void apply(Entity entity, EntityRenderState state, float partialTick) {
        if (!TemporalReplayClient.active()) return;
        var track = TemporalReplayClient.track(entity);
        if (track == null) return;
        if (!track.playing()) {
            var frame = record(entity, track);
            if (frame != null && partialTick > frame.renderedPhase) {
                frame.captureRendered(state, partialTick);
                if (frame.sister != null && state instanceof LivingEntityRenderState body) {
                    frame.sister = MisakaSisterRenderer.Motion.capture(body);
                }
            }
            return;
        }
        var sample = sample(entity, track, partialTick);
        if (sample != null) sample.apply(state);
        if (entity instanceof Avatar avatar && state instanceof AvatarRenderState player) {
            var pose = sample == null ? TemporalAvatarPose.IDLE
                    : sample.from.avatar.interpolate(sample.to.avatar, sample.phase);
            pose.apply(avatar, player);
        }
    }

    private static @Nullable Sample handPose(Avatar player) {
        if (!TemporalReplayClient.active()) return null;
        var track = TemporalReplayClient.track(player);
        if (track == null || !track.playing()) return null;
        // The camera's hand fraction may be pinned at 1 by the freeze anchor.
        float partialTick = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        return sample(player, track, partialTick);
    }

    public static @Nullable FirstPersonSnapshot firstPersonCast(Avatar player) {
        var sample = handPose(player);
        return sample == null || sample.nearest().usingItem ? null
                : sample.from.avatar.interpolateCast(sample.to.avatar, sample.phase);
    }

    public static float firstPersonAttack(Avatar player, InteractionHand hand, float fallback) {
        var sample = handPose(player);
        if (sample == null) return fallback;
        return sample.nearest().swingHand == hand ? sample.swing() : 0;
    }

    record CameraPose(float eyeHeight, float walk, float bob, float hurt, float direction, int duration,
                      boolean preventFlinch) {
        static CameraPose capture(CameraEntityRenderState state, float eyeHeight) {
            return new CameraPose(eyeHeight, state.backwardsInterpolatedWalkDistance, state.bob,
                    state.hurtTime, state.hurtDir, state.hurtDuration, state.preventFlinch);
        }

        void apply(CameraEntityRenderState state) {
            state.backwardsInterpolatedWalkDistance = walk;
            state.bob = bob;
            // GameRenderer divides by hurtDuration for any nonnegative hurt time, including zero.
            state.hurtTime = duration > 0 ? hurt : -1.0F;
            state.hurtDir = direction;
            state.hurtDuration = duration;
            state.preventFlinch = preventFlinch;
        }
    }

    static final class History {
        // N intervals require N+1 distinct endpoints.
        private final Frame[] frames = new Frame[TemporalTimeline.MAX_TICKS + 1];
        private @Nullable EntityType<?> awaiting;
        private long newest = -1;

        void store(Frame frame) {
            frames[Math.floorMod(frame.tick, frames.length)] = frame;
            newest = frame.tick;
        }

        @Nullable Frame at(long tick) {
            var frame = frames[Math.floorMod(tick, frames.length)];
            return frame != null && frame.tick == tick ? frame : null;
        }

        boolean branch(long tick) {
            newest = -1;
            for (int i = 0; i < frames.length; i++) {
                var frame = frames[i];
                if (frame == null) continue;
                if (frame.tick > tick) frames[i] = null;
                else newest = Math.max(newest, frame.tick);
            }
            return newest >= 0;
        }

        @Nullable Sample sample(double time, long firstTick) {
            if (time < firstTick || !Double.isFinite(time)) return null;
            long lower = (long) Math.floor(time);
            long upper = (long) Math.ceil(time);
            Frame a = null;
            Frame b = null;
            // Several server updates can arrive in one client tick. Bridge short gaps only.
            for (int i = 0; i <= 3 && (a == null || b == null); i++) {
                if (a == null && lower - i >= firstTick) a = at(lower - i);
                if (b == null && upper + i <= newest) b = at(upper + i);
            }
            if (a == null && b == null) return null;
            if (a == null) return new Sample(b, b, 0);
            if (b == null || a == b) return new Sample(a, a, 0);
            return new Sample(a, b, (float) ((time - a.tick) / (b.tick - a.tick)));
        }
    }

    static final class Frame {
        final long tick;
        float renderedPhase = -1;
        float age, walk, speed, headWalk, death, hitFeedback, attack, swim, useTicks;
        boolean hurt, inWater, spinning, crouching, flying, swimming, usingItem;
        Pose pose;
        HumanoidArm mainArm;
        InteractionHand swingHand, useHand;
        HumanoidModel.@Nullable ArmPose leftArm, rightArm;
        @Nullable SwingAnimationType swingType;
        TemporalAvatarPose avatar = TemporalAvatarPose.IDLE;
        @Nullable CameraPose camera;
        @Nullable MeshFrame meshWings;
        MisakaSisterRenderer.@Nullable Motion sister;
        RelaySatelliteRenderer.@Nullable Motion satellite;

        Frame(long tick) {
            this.tick = tick;
        }

        void capture(Entity entity) {
            age = (float) TemporalEntityPresentation.sampleAge(entity, 1.0F);
            if (entity instanceof RelaySatelliteEntity relay) satellite = RelaySatelliteRenderer.Motion.capture(relay);
            if (entity instanceof MisakaSisterEntity actor) sister = MisakaSisterRenderer.Motion.capture(actor, age);
            if (!(entity instanceof LivingEntity living)) return;
            meshWings = MeshFrame.capture(living);
            float phase = TemporalEntityPresentation.samplePhase(entity, 1.0F);
            if (!living.isPassenger() && living.isAlive()) {
                walk = living.walkAnimation.position(phase);
                speed = living.walkAnimation.speed(phase);
            }
            headWalk = walk;
            death = living.deathTime > 0 ? living.deathTime + phase : 0;
            hitFeedback = living.getTicksSinceLastKineticHitFeedback(phase);
            hurt = living.hurtTime > 0 || living.deathTime > 0;
            pose = living.getPose();
            inWater = living.isInWater();
            spinning = living.isAutoSpinAttack();
            crouching = living.isCrouching();
            flying = living.isFallFlying();
            swimming = living.isVisuallySwimming();
            swim = living.getSwimAmount(phase);
            mainArm = living.getMainArm();
            swingHand = living.swingingArm == InteractionHand.OFF_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            attack = living.getAttackAnim(phase);
            usingItem = living.isUsingItem();
            useHand = living.getUsedItemHand();
            useTicks = living.getTicksUsingItem(phase);
            if (entity instanceof Avatar actor) avatar = TemporalAvatarPose.capture(actor);
        }

        void captureRendered(EntityRenderState state, float partialTick) {
            if (partialTick <= renderedPhase) return;
            renderedPhase = partialTick;
            age = state.ageInTicks;
            if (state instanceof LivingEntityRenderState body) {
                walk = body.walkAnimationPos;
                speed = body.walkAnimationSpeed;
                headWalk = body.wornHeadAnimationPos;
                death = body.deathTime;
                hitFeedback = body.ticksSinceKineticHitFeedback;
                hurt = body.hasRedOverlay;
                pose = body.pose;
                inWater = body.isInWater;
                spinning = body.isAutoSpinAttack;
            }
            if (state instanceof ArmedEntityRenderState arms) {
                mainArm = arms.mainArm;
                attack = arms.attackTime;
                swingType = arms.swingAnimationType;
                swingHand = arms.attackArm == mainArm ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
                leftArm = arms.leftArmPose;
                rightArm = arms.rightArmPose;
            }
            if (state instanceof HumanoidRenderState human) {
                crouching = human.isCrouching;
                flying = human.isFallFlying;
                swimming = human.isVisuallySwimming;
                swim = human.swimAmount;
                usingItem = human.isUsingItem;
                useHand = human.useItemHand;
                useTicks = human.ticksUsingItem;
            }
        }
    }

    record Sample(Frame from, Frame to, float phase) {
        Frame nearest() {
            return phase < 0.5F ? from : to;
        }

        float age() {
            return Mth.lerp(phase, from.age, to.age);
        }

        @Nullable MeshFrame meshWings() {
            var a = from.meshWings;
            var b = to.meshWings;
            return a == null ? b : b == null ? a : a.interpolate(b, phase);
        }

        @Nullable CameraPose camera() {
            var a = from.camera;
            var b = to.camera;
            if (a == null || a == b) return b;
            if (b == null) return a;
            var discrete = phase < 0.5F ? a : b;
            // A new hit resets the counter; interpolating that jump would play an extra flinch.
            float hurt = b.hurt > a.hurt + 1 ? discrete.hurt : Mth.lerp(phase, a.hurt, b.hurt);
            return new CameraPose(Mth.lerp(phase, a.eyeHeight, b.eyeHeight), Mth.lerp(phase, a.walk, b.walk),
                    Mth.lerp(phase, a.bob, b.bob), hurt, discrete.direction, discrete.duration, discrete.preventFlinch);
        }

        float swing() {
            if (from.swingHand != to.swingHand) return nearest().attack;
            // A completed swing wraps to zero. Do not replay that final interval as a second swing.
            float end = to.attack < from.attack ? to.attack + 1.0F : to.attack;
            return Mth.lerp(phase, from.attack, end) % 1.0F;
        }

        void apply(EntityRenderState state) {
            state.ageInTicks = age();
            var discrete = nearest();
            if (discrete.satellite != null) discrete.satellite.apply(state);
            if (state instanceof LivingEntityRenderState body && discrete.pose != null) {
                body.walkAnimationPos = Mth.lerp(phase, from.walk, to.walk);
                body.walkAnimationSpeed = Mth.lerp(phase, from.speed, to.speed);
                body.wornHeadAnimationPos = Mth.lerp(phase, from.headWalk, to.headWalk);
                body.deathTime = Mth.lerp(phase, from.death, to.death);
                body.ticksSinceKineticHitFeedback = Mth.lerp(phase, from.hitFeedback, to.hitFeedback);
                body.hasRedOverlay = discrete.hurt;
                body.pose = discrete.pose;
                body.isInWater = discrete.inWater;
                body.isAutoSpinAttack = discrete.spinning;
                if (from.sister != null && to.sister != null) from.sister.apply(body, to.sister, phase);
            }
            if (state instanceof ArmedEntityRenderState arms && discrete.mainArm != null) {
                arms.mainArm = discrete.mainArm;
                arms.attackArm = discrete.swingHand == InteractionHand.MAIN_HAND
                        ? discrete.mainArm : discrete.mainArm.getOpposite();
                arms.attackTime = swing();
                if (discrete.swingType != null) arms.swingAnimationType = discrete.swingType;
                if (discrete.leftArm != null) arms.leftArmPose = discrete.leftArm;
                if (discrete.rightArm != null) arms.rightArmPose = discrete.rightArm;
            }
            if (state instanceof HumanoidRenderState human && discrete.useHand != null) {
                human.isCrouching = discrete.crouching;
                human.isFallFlying = discrete.flying;
                human.isVisuallySwimming = discrete.swimming;
                human.swimAmount = Mth.lerp(phase, from.swim, to.swim);
                human.isUsingItem = discrete.usingItem;
                human.useItemHand = discrete.useHand;
                human.ticksUsingItem = Mth.lerp(phase, from.useTicks, to.useTicks);
            }
        }
    }
}
