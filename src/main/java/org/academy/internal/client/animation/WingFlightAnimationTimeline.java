package org.academy.internal.client.animation;

import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;

public final class WingFlightAnimationTimeline {
    private Phase phase = Phase.IDLE;
    private WingFlightPose.Pose target = WingFlightPose.Pose.IDLE;
    private double phaseStartTick;
    private double lastTick = Double.NEGATIVE_INFINITY;

    public Playback update(WingFlightPose.Pose requested, double nowTick) {
        if (requested == null || !Double.isFinite(nowTick)) {
            throw new IllegalArgumentException("Wing-flight timeline input is invalid");
        }
        if (nowTick < lastTick) reset(nowTick);
        lastTick = nowTick;
        advance(nowTick);
        if (requested != target) {
            transitionTo(requested, nowTick);
            advance(nowTick);
        }
        var elapsed = nowTick - phaseStartTick;
        if (phase.isFastTransition() && (phase == Phase.START_FLYING_FAST) != (target == WingFlightPose.Pose.FAST)) {
            elapsed = phase.durationTicks - elapsed;
        }
        return new Playback(phase, (float) (Math.max(0.0D, elapsed) / 20.0D));
    }

    private void transitionTo(WingFlightPose.Pose requested, double nowTick) {
        if (phase.isFastTransition()) {
            if ((requested == WingFlightPose.Pose.FAST) != (target == WingFlightPose.Pose.FAST)) reverse(phase, nowTick);
        } else if (phase == Phase.FLYING_FAST) {
            start(Phase.QUIT_FLYING_FAST, nowTick);
        } else if (requested == WingFlightPose.Pose.IDLE) {
            if (phase == Phase.START_FLYING_SLOW) reverse(Phase.STOP_FLYING_SLOW, nowTick);
            else start(Phase.STOP_FLYING_SLOW, nowTick);
        } else if (phase == Phase.IDLE) {
            start(Phase.START_FLYING_SLOW, nowTick);
        } else if (phase == Phase.STOP_FLYING_SLOW) {
            reverse(Phase.START_FLYING_SLOW, nowTick);
        } else if (phase == Phase.FLYING_SLOW && requested == WingFlightPose.Pose.FAST) {
            start(Phase.START_FLYING_FAST, nowTick);
        }
        target = requested;
    }

    private void advance(double nowTick) {
        while (phase.durationTicks > 0.0f
                && nowTick - phaseStartTick >= phase.durationTicks) {
            phaseStartTick += phase.durationTicks;
            phase = switch (phase) {
                case START_FLYING_SLOW, STOP_FLYING_SLOW -> switch (target) {
                    case IDLE -> Phase.IDLE;
                    case SLOW -> Phase.FLYING_SLOW;
                    case FAST -> Phase.START_FLYING_FAST;
                };
                case START_FLYING_FAST, QUIT_FLYING_FAST -> switch (target) {
                    case IDLE -> Phase.STOP_FLYING_SLOW;
                    case SLOW -> Phase.FLYING_SLOW;
                    case FAST -> Phase.FLYING_FAST;
                };
                default -> phase;
            };
        }
    }

    private void reset(double nowTick) {
        phase = Phase.IDLE;
        target = WingFlightPose.Pose.IDLE;
        phaseStartTick = nowTick;
    }

    private void start(Phase next, double nowTick) {
        phase = next;
        phaseStartTick = nowTick;
    }

    private void reverse(Phase next, double nowTick) {
        var elapsed = nowTick - phaseStartTick;
        phase = next;
        phaseStartTick = nowTick - (next.durationTicks - elapsed);
    }

    public record Playback(Phase phase, float elapsedSeconds) {
        public float clipTimeSeconds() {
            if (phase != Phase.STOP_FLYING_SLOW) return elapsedSeconds;
            return Math.max(0.0f, phase.durationTicks / 20.0f - elapsedSeconds);
        }
    }

    public enum Phase {
        IDLE(0.0f),
        START_FLYING_SLOW(10.0f),
        FLYING_SLOW(0.0f),
        START_FLYING_FAST(20.0f),
        FLYING_FAST(0.0f),
        QUIT_FLYING_FAST(10.0f),
        STOP_FLYING_SLOW(10.0f);

        private final float durationTicks;

        public boolean isFastTransition() {
            return this == START_FLYING_FAST || this == QUIT_FLYING_FAST;
        }

        Phase(float durationTicks) {
            this.durationTicks = durationTicks;
        }
    }
}
