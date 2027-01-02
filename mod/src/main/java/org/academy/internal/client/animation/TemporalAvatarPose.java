package org.academy.internal.client.animation;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import org.academy.api.client.animation.WingFlightAnimationTimeline.Phase;
import org.academy.api.client.animation.WingFlightAnimationTimeline.Playback;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;

public record TemporalAvatarPose(Playback flight,
                                 @Nullable FirstPersonSnapshot cast, boolean compact, boolean airborne) {
    public static final TemporalAvatarPose IDLE = new TemporalAvatarPose(
            new Playback(Phase.IDLE, 0), null, false, false);
    private static Function<Avatar, @Nullable FirstPersonSnapshot> avatarPose = actor -> null;

    public static TemporalAvatarPose capture(Avatar avatar) {
        var flight = WingFlightAnimationClient.sample(avatar, 1.0F);
        var cast = avatarPose.apply(avatar);
        if (flight.phase() == Phase.IDLE && cast == null) return IDLE;
        boolean airborne = flight.phase() != Phase.IDLE || !avatar.onGround() || avatar.isFallFlying() || avatar.isInWater();
        return new TemporalAvatarPose(flight, cast, WingFlightPose.usesCompactCollision(avatar), airborne);
    }

    public static void registerCastSampler(Function<Avatar, @Nullable FirstPersonSnapshot> sampler) {
        avatarPose = Objects.requireNonNull(sampler);
    }

    public void apply(Avatar avatar, AvatarRenderState state) {
        WingFlightAnimationClient.apply(avatar, state, flight, compact);
        SkillCastAnimationClient.apply(state, cast, airborne);
    }

    public TemporalAvatarPose interpolate(TemporalAvatarPose next, float t) {
        if (this == next || t <= 0) return this;
        if (t >= 1) return next;
        var nearest = t < 0.5F ? this : next;
        var body = nearest.flight;
        if (flight.phase() == next.flight.phase()
                && (flight.phase().isFastTransition() || next.flight.elapsedSeconds() >= flight.elapsedSeconds())) {
            body = new Playback(flight.phase(), Mth.lerp(t, flight.elapsedSeconds(), next.flight.elapsedSeconds()));
        }
        return new TemporalAvatarPose(body, interpolateCast(next, t),
                nearest.compact, nearest.airborne);
    }

    public @Nullable FirstPersonSnapshot interpolateCast(TemporalAvatarPose next, float t) {
        var a = cast;
        var b = next.cast;
        if (a == b || t <= 0) return a;
        if (t >= 1) return b;
        if (a == null || b == null || a.pose() != b.pose() || a.mirrorHand() != b.mirrorHand()
                || b.elapsedSeconds() < a.elapsedSeconds()) {
            return t < 0.5F ? a : b;
        }
        return new FirstPersonSnapshot(a.pose(), Mth.lerp(t, a.weight(), b.weight()),
                Mth.lerp(t, a.normalizedProgress(), b.normalizedProgress()),
                Mth.lerp(t, a.elapsedSeconds(), b.elapsedSeconds()),
                Mth.lerp(t, a.chargeProgress(), b.chargeProgress()), a.mirrorHand(),
                Mth.lerp(t, a.rollRadians(), b.rollRadians()), a.forwardX(), a.forwardY(), a.forwardZ());
    }

    public record FirstPersonSnapshot(SkillCastPoseId pose, float weight, float normalizedProgress,
                                      float elapsedSeconds, float chargeProgress, boolean mirrorHand,
                                      float rollRadians, float forwardX, float forwardY, float forwardZ) {
    }
}
