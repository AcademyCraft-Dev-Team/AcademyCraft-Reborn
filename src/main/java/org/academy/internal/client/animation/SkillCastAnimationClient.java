package org.academy.internal.client.animation;

import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.base.GeoRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.client.misaka.MisakaCarryClient;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.network.SkillCastPosePacket;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.HashMap;
import java.util.Map;

/**
 * Client runtime for full-body zero-separation skill casting animations (third-person and first-person).
 *
 * <p>Drives {@link KinematicPlayerRig} from waist-pivoted forward kinematics so torso twist/pitch
 * never detaches the head, shoulders, arms, armor layers, or hips, and coordinates with
 * {@link FirstPersonCastRenderer}, {@link SkillCastCameraImpulse}, and {@link TemporalPresentationClock}.</p>
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class SkillCastAnimationClient {
    private static final float FADE_IN_TICKS = 1.6f;
    private static final float FADE_OUT_TICKS = 2.8f;
    private static final long NANOS_PER_SERVER_TICK = 50_000_000L;
    private static final int MAX_ENTRIES = 256;
    private static final DataTicket<EvaluatedOverlay> OVERLAY_TICKET =
            DataTicket.create("academy:skill_cast_overlay", EvaluatedOverlay.class);

    private static final Map<Integer, ActivePose> ACTIVE = new HashMap<>();
    private static @Nullable ClientLevel trackedLevel;

    private SkillCastAnimationClient() {
    }

    public static void init() {
        MisakaNetworkClient.NETWORK_MANAGER.register(SkillCastAnimationClient.class);
    }

    @SubscribePacket
    public static void onPacket(SkillCastPosePacket packet) {
        var mc = Minecraft.getInstance();
        if (!mc.isSameThread()) {
            mc.execute(() -> onPacket(packet));
            return;
        }
        var level = mc.level;
        if (level != trackedLevel) {
            reset(level);
        }
        if (level == null || !level.dimension().identifier().equals(packet.dimension)) {
            return;
        }
        boolean active = (packet.flags & SkillCastPosePacket.FLAG_ACTIVE) != 0;
        boolean looping = (packet.flags & SkillCastPosePacket.FLAG_LOOPING) != 0;
        boolean mirrorHand = (packet.flags & SkillCastPosePacket.FLAG_MIRROR_HAND) != 0;
        boolean charging = (packet.flags & SkillCastPosePacket.FLAG_CHARGING) != 0;
        var entity = level.getEntity(packet.actorEntityId);
        if (entity == null) {
            if (!active || packet.pose == SkillCastPoseId.NONE || packet.durationTicks <= 0) {
                ACTIVE.remove(packet.actorEntityId);
            }
            return;
        }
        double now = TemporalPresentationClock.sampleEntityTicks(entity);
        long nowNanos = TemporalPresentationClock.frameNanos();
        long leaseNanos = Math.max(packet.durationTicks, 20) * NANOS_PER_SERVER_TICK;

        if (!active || packet.pose == SkillCastPoseId.NONE || packet.durationTicks <= 0) {
            var existing = ACTIVE.get(packet.actorEntityId);
            if (existing != null && existing.entity == entity) {
                existing.pendingResume = null;
                if (TemporalPresentationClock.effectiveEntityRate(entity) <= 0.0D) {
                    ACTIVE.remove(packet.actorEntityId);
                } else {
                    existing.beginFadeOut(now);
                }
            } else {
                ACTIVE.remove(packet.actorEntityId);
            }
            return;
        }

        var existing = ACTIVE.get(packet.actorEntityId);
        // Under slow-motion (e.g. 0.25x), do not let a routine server background-loop refresh truncate
        // an in-progress client one-shot; queue it to resume seamlessly once the one-shot finishes.
        if (existing != null
                && existing.entity == entity
                && !existing.looping
                && !existing.fadingOut
                && looping
                && !charging
                && now < existing.expiresAtTick) {
            existing.pendingResume = new PendingLoop(
                    packet.pose, mirrorHand, Math.max(1, packet.durationTicks),
                    nowNanos + leaseNanos, packet.rollRadians
            );
            return;
        }
        // Loop/charge refresh extends wall-clock lease and updates target charge progress without restarting.
        if (existing != null
                && existing.entity == entity
                && existing.looping
                && looping
                && existing.pose == packet.pose
                && existing.mirrorHand == mirrorHand
                && !existing.fadingOut) {
            existing.leaseExpiresAtNanos = nowNanos + leaseNanos;
            existing.expiresAtTick = now + packet.durationTicks;
            existing.rollRadians = packet.rollRadians;
            existing.charging = charging;
            existing.targetChargeProgress = packet.chargeProgress;
            return;
        }

        if (ACTIVE.size() >= MAX_ENTRIES && !ACTIVE.containsKey(packet.actorEntityId)) {
            prune(level);
            if (ACTIVE.size() >= MAX_ENTRIES) {
                var oldest = ACTIVE.entrySet().stream()
                        .min(java.util.Comparator.comparingDouble(e -> e.getValue().startedAtTick))
                        .orElse(null);
                if (oldest != null) ACTIVE.remove(oldest.getKey());
            }
        }

        var look = entity.getLookAngle();
        float fx = (float) look.x;
        float fy = (float) look.y;
        float fz = (float) look.z;
        float initialCharge = charging ? packet.chargeProgress : 0.0f;
        ACTIVE.put(packet.actorEntityId, new ActivePose(
                entity,
                packet.pose,
                looping,
                charging,
                mirrorHand,
                now,
                Math.max(1, packet.durationTicks),
                now + packet.durationTicks,
                nowNanos + leaseNanos,
                packet.rollRadians,
                fx,
                fy,
                fz,
                initialCharge
        ));

        // Trigger restrained damped camera micro-impulse for local player's one-shot burst casts.
        if (!looping && entity == mc.player && mc.options.getCameraType().isFirstPerson()) {
            boolean effectiveMirror = mirrorHand ^ (mc.player.getMainArm() == HumanoidArm.LEFT);
            CastPoseChoreography.triggerCameraImpulse(packet.pose, packet.rollRadians, effectiveMirror);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (level != trackedLevel) {
            reset(level);
            return;
        }
        if (level == null || ACTIVE.isEmpty()) return;
        prune(level);
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel) {
            var existing = ACTIVE.get(event.getEntity().getId());
            if (existing != null && existing.entity == event.getEntity()) {
                ACTIVE.remove(event.getEntity().getId());
            }
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level) {
            if (level == trackedLevel) {
                reset(null);
            } else {
                ACTIVE.values().removeIf(pose -> pose.entity.level() == level);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset(null);
    }

    private static void reset(@Nullable ClientLevel next) {
        ACTIVE.clear();
        trackedLevel = next;
    }

    private static void prune(ClientLevel level) {
        long nowNanos = TemporalPresentationClock.frameNanos();
        boolean paused = Minecraft.getInstance().isPaused();
        var resumed = new HashMap<Integer, ActivePose>();
        ACTIVE.entrySet().removeIf(entry -> {
            var pose = entry.getValue();
            var entity = level.getEntity(entry.getKey());
            if (entity == null || entity != pose.entity || entity.isRemoved() || !entity.isAlive()) return true;
            double now = TemporalPresentationClock.sampleEntityTicks(entity);
            if (pose.looping && !pose.fadingOut) {
                if (!paused && nowNanos > pose.leaseExpiresAtNanos) {
                    if (TemporalPresentationClock.effectiveEntityRate(entity) <= 0.0D) {
                        return true;
                    }
                    pose.beginFadeOut(now);
                }
                return false;
            }
            double endTick = pose.fadingOut ? pose.fadeOutStartTick : pose.expiresAtTick;
            if (!pose.looping && pose.pendingResume != null && now >= pose.expiresAtTick) {
                var pending = pose.pendingResume;
                if (nowNanos <= pending.leaseExpiresAtNanos) {
                    var look = entity.getLookAngle();
                    resumed.put(entry.getKey(), new ActivePose(
                            entity, pending.pose, true, false, pending.mirrorHand,
                            now, pending.durationTicks, now + pending.durationTicks,
                            pending.leaseExpiresAtNanos, pending.rollRadians,
                            (float) look.x, (float) look.y, (float) look.z, 0.0f
                    ));
                }
                return true;
            }
            return now > endTick + FADE_OUT_TICKS + 1.0D;
        });
        ACTIVE.putAll(resumed);
    }

    public static void prepareRenderState(Avatar avatar, AvatarRenderState state, float partialTick) {
        var level = Minecraft.getInstance().level;
        var geoState = (GeoRenderState) state;
        if (level == null || level != trackedLevel) {
            geoState.addGeckolibData(OVERLAY_TICKET, null);
            return;
        }
        var active = ACTIVE.get(avatar.getId());
        if (active == null || active.entity != avatar) {
            geoState.addGeckolibData(OVERLAY_TICKET, null);
            return;
        }
        double nowTicks = TemporalPresentationClock.sampleEntityTicks(avatar);
        float weight = active.weightAt(nowTicks);
        if (weight <= 0.005f) {
            geoState.addGeckolibData(OVERLAY_TICKET, null);
            return;
        }
        float charge = active.sampleSmoothedCharge(nowTicks);
        float elapsedSec = (float) Math.max(0.0D, (nowTicks - active.startedAtTick) / 20.0D);
        float normalizedU = active.normalizedProgress(nowTicks);
        boolean mirror = active.mirrorHand ^ (avatar.getMainArm() == HumanoidArm.LEFT);
        boolean wingFlying = WingFlightAnimationClient.bonePose(state) != null;
        boolean airborneOrFlying = wingFlying || !avatar.onGround() || avatar.isFallFlying() || avatar.isInWater();

        geoState.addGeckolibData(OVERLAY_TICKET, new EvaluatedOverlay(
                active.pose,
                weight,
                normalizedU,
                elapsedSec,
                charge,
                mirror,
                active.rollRadians,
                active.forwardX,
                active.forwardY,
                active.forwardZ,
                airborneOrFlying
        ));
    }

    /**
     * Applies the solved zero-separation full-body FK pose onto the player and matching armor models.
     */
    public static boolean applyUpperBodyOverlay(HumanoidModel<?> model, AvatarRenderState state) {
        if (MisakaCarryClient.shouldApplyCarryArmPose(state.id)) return false;
        if (state.isUsingItem) return false;
        var overlay = ((GeoRenderState) state).getGeckolibData(OVERLAY_TICKET);
        if (overlay == null || overlay.weight <= 0.005f) return false;

        boolean attacking = state.attackTime > 0.0f;
        boolean skipRightArm = attacking && state.attackArm == HumanoidArm.RIGHT;
        boolean skipLeftArm = attacking && state.attackArm == HumanoidArm.LEFT;

        var target = new KinematicPlayerRig.PoseTarget();
        boolean worldPlane = CastPoseChoreography.usesWorldProjectedSlashPlane(overlay.pose);
        CastPoseChoreography.evaluate(
                overlay.pose,
                overlay.normalizedU,
                overlay.elapsedSeconds,
                overlay.chargeProgress,
                overlay.rollRadians,
                overlay.forwardX,
                overlay.forwardY,
                overlay.forwardZ,
                worldPlane && overlay.mirrored,
                target
        );
        if (overlay.mirrored && !worldPlane) {
            target.mirrorInPlace();
        }
        if (!overlay.pose.fullBody()) {
            target.legWeight = 0.0f;
            target.pelvisX = 0.0f;
            target.pelvisY = 0.0f;
            target.pelvisZ = 0.0f;
        }

        KinematicPlayerRig.apply(
                model,
                target,
                overlay.weight,
                state.walkAnimationSpeed,
                overlay.airborneOrFlying,
                skipRightArm,
                skipLeftArm
        );
        return true;
    }

    /** Samples the current local player's first-person animation state (null if idle). */
    public static @Nullable FirstPersonSnapshot sampleFirstPerson(AbstractClientPlayer player) {
        var level = Minecraft.getInstance().level;
        if (level == null || level != trackedLevel || player.isUsingItem()) return null;
        var active = ACTIVE.get(player.getId());
        if (active == null || active.entity != player) return null;
        double nowTicks = TemporalPresentationClock.sampleEntityTicks(player);
        float weight = active.weightAt(nowTicks);
        if (weight <= 0.005f) return null;
        return new FirstPersonSnapshot(
                active.pose,
                weight,
                active.normalizedProgress(nowTicks),
                (float) Math.max(0.0D, (nowTicks - active.startedAtTick) / 20.0D),
                active.sampleSmoothedCharge(nowTicks),
                active.mirrorHand,
                active.rollRadians,
                active.forwardX,
                active.forwardY,
                active.forwardZ
        );
    }

    /**
     * Attempts to render an active empty cast arm (main hand or dual-arm offhand) using the
     * outer-shoulder-anchored Epic Fight curved-elbow mesh.
     */
    public static boolean trySubmitFirstPersonEmptyArm(
            AbstractClientPlayer player,
            InteractionHand hand,
            ItemStack itemStack,
            ItemStack mainHandStack,
            ItemStack offHandStack,
            float inverseArmHeight,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int packedLight
    ) {
        var snap = sampleFirstPerson(player);
        if (snap == null) return false;
        return FirstPersonCastRenderer.trySubmitCurvedEmptyArm(
                player, hand, itemStack, mainHandStack, offHandStack,
                inverseArmHeight, poseStack, collector, packedLight, snap
        );
    }

    /** Applies the shoulder-pivoted first-person cast transform onto a held-item hand's PoseStack. */
    public static boolean applyFirstPersonTransform(
            AbstractClientPlayer player,
            InteractionHand hand,
            ItemStack itemStack,
            ItemStack mainHandStack,
            ItemStack offHandStack,
            float partialTick,
            PoseStack poseStack
    ) {
        var snap = sampleFirstPerson(player);
        if (snap == null) return false;
        return FirstPersonCastRenderer.applyHeldItemTransform(
                player, hand, itemStack, mainHandStack, offHandStack, poseStack, snap
        );
    }

    public record FirstPersonSnapshot(
            SkillCastPoseId pose,
            float weight,
            float normalizedProgress,
            float elapsedSeconds,
            float chargeProgress,
            boolean mirrorHand,
            float rollRadians,
            float forwardX,
            float forwardY,
            float forwardZ
    ) {
    }

    private record EvaluatedOverlay(
            SkillCastPoseId pose,
            float weight,
            float normalizedU,
            float elapsedSeconds,
            float chargeProgress,
            boolean mirrored,
            float rollRadians,
            float forwardX,
            float forwardY,
            float forwardZ,
            boolean airborneOrFlying
    ) {
    }

    private record PendingLoop(
            SkillCastPoseId pose,
            boolean mirrorHand,
            int durationTicks,
            long leaseExpiresAtNanos,
            float rollRadians
    ) {
    }

    private static final class ActivePose {
        final Entity entity;
        final SkillCastPoseId pose;
        final boolean looping;
        boolean charging;
        final boolean mirrorHand;
        final double startedAtTick;
        final int durationTicks;
        double expiresAtTick;
        long leaseExpiresAtNanos;
        float rollRadians;
        final float forwardX;
        final float forwardY;
        final float forwardZ;
        float targetChargeProgress;
        float smoothedChargeProgress;
        double lastChargeSampleTick;
        boolean fadingOut;
        double fadeOutStartTick;
        @Nullable PendingLoop pendingResume;

        ActivePose(
                Entity entity,
                SkillCastPoseId pose,
                boolean looping,
                boolean charging,
                boolean mirrorHand,
                double startedAtTick,
                int durationTicks,
                double expiresAtTick,
                long leaseExpiresAtNanos,
                float rollRadians,
                float forwardX,
                float forwardY,
                float forwardZ,
                float initialCharge
        ) {
            this.entity = entity;
            this.pose = pose;
            this.looping = looping;
            this.charging = charging;
            this.mirrorHand = mirrorHand;
            this.startedAtTick = startedAtTick;
            this.durationTicks = Math.max(1, durationTicks);
            this.expiresAtTick = expiresAtTick;
            this.leaseExpiresAtNanos = leaseExpiresAtNanos;
            this.rollRadians = rollRadians;
            this.forwardX = forwardX;
            this.forwardY = forwardY;
            this.forwardZ = forwardZ;
            this.targetChargeProgress = Mth.clamp(initialCharge, 0.0f, 1.0f);
            this.smoothedChargeProgress = this.targetChargeProgress;
            this.lastChargeSampleTick = startedAtTick;
        }

        void beginFadeOut(double now) {
            if (fadingOut) return;
            fadingOut = true;
            fadeOutStartTick = now;
            expiresAtTick = Math.min(expiresAtTick, now);
        }

        float normalizedProgress(double nowTicks) {
            if (looping) return 0.5f;
            double elapsed = Math.max(0.0D, nowTicks - startedAtTick);
            return (float) Mth.clamp(elapsed / (double) durationTicks, 0.0D, 1.0D);
        }

        float sampleSmoothedCharge(double nowTicks) {
            double dtTicks = Math.max(0.0D, nowTicks - lastChargeSampleTick);
            lastChargeSampleTick = nowTicks;
            if (dtTicks > 0.0D) {
                float alpha = 1.0f - (float) Math.exp(-dtTicks * 0.45D);
                smoothedChargeProgress = Mth.lerp(alpha, smoothedChargeProgress, targetChargeProgress);
            }
            return Mth.clamp(smoothedChargeProgress, 0.0f, 1.0f);
        }

        float weightAt(double nowTicks) {
            double age = nowTicks - startedAtTick;
            if (age < 0.0) return 0.0f;
            float fadeIn = MotionCurves.smoothStep((float) Math.min(1.0, age / FADE_IN_TICKS));
            if (looping && !fadingOut) {
                return fadeIn;
            }
            double tailStart = fadingOut ? fadeOutStartTick : (expiresAtTick - FADE_OUT_TICKS);
            if (nowTicks <= tailStart) return fadeIn;
            double tailElapsed = nowTicks - tailStart;
            float fadeOut = 1.0f - MotionCurves.smoothStep((float) Math.min(1.0, tailElapsed / FADE_OUT_TICKS));
            return fadeIn * fadeOut;
        }
    }
}
