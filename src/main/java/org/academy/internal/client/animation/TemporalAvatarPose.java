package org.academy.internal.client.animation;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import org.academy.internal.client.animation.SkillCastAnimationClient.FirstPersonSnapshot;
import org.academy.internal.client.animation.WingFlightAnimationTimeline.Phase;
import org.academy.internal.client.animation.WingFlightAnimationTimeline.Playback;
import org.academy.internal.client.renderer.entity.layers.DarkmatterSixWingLayer;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.jspecify.annotations.Nullable;

/** Sample clip inputs, not a live state machine or a mutable set of GeckoLib bones. */
public record TemporalAvatarPose(Playback flight, SixWingMotion.@Nullable Frame wings,
                                 @Nullable FirstPersonSnapshot cast, boolean compact, boolean airborne) {
    public static final TemporalAvatarPose IDLE = new TemporalAvatarPose(
            new Playback(Phase.IDLE, 0), null, null, false, false);

    public static TemporalAvatarPose capture(Avatar avatar) {
        var flight = WingFlightAnimationClient.sample(avatar, 1.0F);
        var wings = DarkmatterSixWingLayer.sample(avatar, flight);
        var cast = SkillCastAnimationClient.capture(avatar);
        if (flight.phase() == Phase.IDLE && wings == null && cast == null) return IDLE;
        boolean airborne = flight.phase() != Phase.IDLE || !avatar.onGround() || avatar.isFallFlying() || avatar.isInWater();
        return new TemporalAvatarPose(flight, wings, cast, WingFlightPose.usesCompactCollision(avatar), airborne);
    }

    public void apply(Avatar avatar, AvatarRenderState state) {
        WingFlightAnimationClient.apply(avatar, state, flight, wings, compact);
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
        return new TemporalAvatarPose(body, blendWings(wings, next.wings, t), interpolateCast(next, t),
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

    private static SixWingMotion.@Nullable Frame blendWings(SixWingMotion.@Nullable Frame a,
                                                            SixWingMotion.@Nullable Frame b, float t) {
        if (a == null || b == null) return t < 0.5F ? a : b;
        return new SixWingMotion.Frame(Mth.lerp(t, a.opening(), b.opening()), blend(a.sweep(), b.sweep(), t),
                blend(a.elevation(), b.elevation(), t), blend(a.twist(), b.twist(), t));
    }

    private static float[] blend(float[] a, float[] b, float t) {
        var values = new float[a.length];
        for (int i = 0; i < values.length; i++) values[i] = Mth.lerp(t, a[i], b[i]);
        return values;
    }
}
