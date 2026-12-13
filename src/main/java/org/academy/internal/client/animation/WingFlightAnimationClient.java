package org.academy.internal.client.animation;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.input.InputSystem;
import org.academy.internal.client.definitions.WingFlightAnimations;
import org.academy.internal.client.renderer.entity.layers.DarkmatterSixWingLayer;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Resolves synchronized wing controls into per-avatar animation playback.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class WingFlightAnimationClient {
    private static final Map<Avatar, TrackedTimeline> TIMELINES = new IdentityHashMap<>();
    private static final DataTicket<BonePose> BONE_POSE = DataTicket.create("academy:wing_flight_pose", BonePose.class);

    private WingFlightAnimationClient() {
    }

    public static void prepareRenderState(
            Avatar avatar,
            AvatarRenderState state,
            float partialTick
    ) {
        var playback = sample(avatar, partialTick);
        apply(avatar, state, playback, DarkmatterSixWingLayer.sample(avatar, playback), WingFlightPose.usesCompactCollision(avatar));
    }

    public static void apply(Avatar avatar, AvatarRenderState state, WingFlightAnimationTimeline.Playback playback,
                             SixWingMotion.@Nullable Frame wings, boolean compact) {
        DarkmatterSixWingLayer.apply(avatar, state, wings);
        var geoState = (GeoRenderState) state;
        var bones = WingFlightAnimations.sample(playback, geoState);
        geoState.addGeckolibData(BONE_POSE, bones == null ? null : new BonePose(bones));
        if (compact) suppressVanillaCompactPoseAnimation(state);
    }

    static void suppressVanillaCompactPoseAnimation(AvatarRenderState state) {
        // FALL_FLYING supplies the one-block collision box. Without vanilla's fall-flying
        // flag, LivingEntity treats that pose as visual swimming and AvatarRenderer adds
        // another -90-degree body rotation on top of the authored Gecko animation.
        state.isVisuallySwimming = false;
        state.swimAmount = 0.0f;
    }

    public static WingFlightAnimationTimeline.Playback sample(
            Avatar avatar,
            float partialTick
    ) {
        var tracked = TIMELINES.get(avatar);
        boolean frozen = TemporalPresentationClock.effectiveEntityRate(avatar) <= 0.0D;
        var requested = (frozen && tracked != null) ? tracked.lastRequested : requestedPose(avatar);
        if (tracked == null) {
            tracked = new TrackedTimeline(requested);
            TIMELINES.put(avatar, tracked);
        } else {
            tracked.lastRequested = requested;
        }
        var playback = tracked.timeline.update(requested, TemporalPresentationClock.sampleEntityTicks(avatar));
        if (requested == WingFlightPose.Pose.IDLE
                && playback.phase() == WingFlightAnimationTimeline.Phase.IDLE) {
            TIMELINES.remove(avatar);
        }
        return playback;
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel && event.getEntity() instanceof Avatar avatar) {
            TIMELINES.remove(avatar);
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level) {
            TIMELINES.keySet().removeIf(avatar -> avatar.level() == level);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        TIMELINES.clear();
    }

    private static final class TrackedTimeline {
        final WingFlightAnimationTimeline timeline = new WingFlightAnimationTimeline();
        WingFlightPose.Pose lastRequested;

        TrackedTimeline(WingFlightPose.Pose initial) {
            this.lastRequested = initial;
        }
    }

    /** The body and every armor layer share one Gecko evaluation per render state. */
    public static Map<String, BoneSnapshot> bonePose(AvatarRenderState state) {
        var pose = ((GeoRenderState) state).getGeckolibData(BONE_POSE);
        return pose == null ? null : pose.bones();
    }

    private record BonePose(Map<String, BoneSnapshot> bones) {}

    private static WingFlightPose.Pose requestedPose(Avatar avatar) {
        if (avatar.getData(AttachmentTypes.DARKMATTER_SIX_WINGS.get())) {
            return avatar.getData(AttachmentTypes.SIX_WING_FLIGHT.get()).playerPose;
        }
        var minecraft = Minecraft.getInstance();
        if (avatar == minecraft.player && WingFlightPose.hasActiveWing(avatar)) {
            if (minecraft.gui.screen() != null) return WingFlightPose.Pose.IDLE;
            if (down(GLFW_KEY_SPACE)) return WingFlightPose.Pose.FAST;
            var forward = down(GLFW_KEY_W);
            var backward = down(GLFW_KEY_S);
            var left = down(GLFW_KEY_A);
            var right = down(GLFW_KEY_D);
            return forward != backward || left != right
                    ? WingFlightPose.Pose.SLOW : WingFlightPose.coastingPose(avatar);
        }
        return avatar.getData(AttachmentTypes.WING_FLIGHT_POSE.get());
    }

    private static boolean down(int key) {
        return InputSystem.isDown(InputSystem.InputType.KEYBOARD, key);
    }
}
