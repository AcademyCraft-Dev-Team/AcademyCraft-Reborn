package org.academy.internal.client.animation;

import org.academy.api.common.ability.WingPose;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.renderer.base.GeoRenderState;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.Avatar;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.input.InputSystem;
import org.academy.internal.client.definitions.WingFlightAnimations;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

@EventBusSubscriber(Dist.CLIENT)
public final class WingFlightAnimationClient {
    private static final Map<Avatar, TrackedTimeline> TIMELINES = new IdentityHashMap<>();
    private static final Map<Integer, WingFlightAnimationTimeline.Playback> PLAYBACKS = new HashMap<>();
    private static final ContextKey<BonePose> BONE_POSE =
            new ContextKey<>(AcademyCraft.academy("wing_flight_pose"));

    private WingFlightAnimationClient() {
    }

    public static void prepareRenderState(
            Avatar avatar,
            AvatarRenderState state,
            float partialTick
    ) {
        var playback = sample(avatar, partialTick);
        apply(avatar, state, playback, WingFlightPose.usesCompactCollision(avatar));
    }

    public static void apply(
            Avatar avatar,
            AvatarRenderState state,
            WingFlightAnimationTimeline.Playback playback,
            boolean compact
    ) {
        PLAYBACKS.put(avatar.getId(), playback);
        var geoState = state instanceof GeoRenderState geo ? geo : new GeoRenderState.Impl();
        var bones = WingFlightAnimations.sample(playback, geoState);
        state.setRenderData(BONE_POSE, bones == null ? null : new BonePose(bones));
        if (compact) suppressVanillaCompactPoseAnimation(state);
    }

    static void suppressVanillaCompactPoseAnimation(AvatarRenderState state) {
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
        if (requested == WingPose.IDLE
                && playback.phase() == WingFlightAnimationTimeline.Phase.IDLE) {
            TIMELINES.remove(avatar);
            PLAYBACKS.remove(avatar.getId());
        } else {
            PLAYBACKS.put(avatar.getId(), playback);
        }
        return playback;
    }

    public static WingFlightAnimationTimeline.@Nullable Playback playback(int entityId) {
        return PLAYBACKS.get(entityId);
    }

    public static @Nullable Map<String, BoneSnapshot> bonePose(AvatarRenderState state) {
        var pose = state.getRenderData(BONE_POSE);
        return pose == null ? null : pose.bones();
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel && event.getEntity() instanceof Avatar avatar) {
            TIMELINES.remove(avatar);
            PLAYBACKS.remove(avatar.getId());
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level) {
            TIMELINES.keySet().removeIf(avatar -> {
                if (avatar.level() == level) {
                    PLAYBACKS.remove(avatar.getId());
                    return true;
                }
                return false;
            });
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        TIMELINES.clear();
        PLAYBACKS.clear();
    }

    private static final class TrackedTimeline {
        final WingFlightAnimationTimeline timeline = new WingFlightAnimationTimeline();
        WingPose lastRequested;

        TrackedTimeline(WingPose initial) {
            this.lastRequested = initial;
        }
    }

    private record BonePose(Map<String, BoneSnapshot> bones) {
    }

    private static WingPose requestedPose(Avatar avatar) {
        var override = ClientAddonHooks.wingFlightPoseOverride(avatar);
        if (override != null) return override;
        var minecraft = Minecraft.getInstance();
        if (avatar == minecraft.player && WingFlightPose.hasActiveWing(avatar)) {
            if (minecraft.gui.screen() != null) return WingPose.IDLE;
            if (down(InputConstants.KEY_SPACE)) return WingPose.FAST;
            var forward = down(InputConstants.KEY_W);
            var backward = down(InputConstants.KEY_S);
            var left = down(InputConstants.KEY_A);
            var right = down(InputConstants.KEY_D);
            return forward != backward || left != right
                    ? WingPose.SLOW : WingFlightPose.coastingPose(avatar);
        }
        return avatar.getData(AttachmentTypes.WING_FLIGHT_POSE.get());
    }

    private static boolean down(int key) {
        return InputSystem.isDown(InputSystem.InputType.KEYBOARD, key);
    }
}
