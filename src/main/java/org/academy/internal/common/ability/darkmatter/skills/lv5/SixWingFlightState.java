package org.academy.internal.common.ability.darkmatter.skills.lv5;

import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;

public enum SixWingFlightState {
    GROUND(WingFlightPose.Pose.IDLE), HOVER(WingFlightPose.Pose.IDLE),
    SLOW(WingFlightPose.Pose.SLOW), FAST(WingFlightPose.Pose.FAST);

    public final WingFlightPose.Pose playerPose;

    SixWingFlightState(WingFlightPose.Pose playerPose) {
        this.playerPose = playerPose;
    }

    public static final class Tracker {
        private Vec3 previous;
        private SixWingFlightState state = GROUND;
        private int crossingTicks;
        private int stillTicks;

        public SixWingFlightState sample(boolean flying, Vec3 position, float flyingSpeed) {
            Vec3 delta = previous == null ? Vec3.ZERO : position.subtract(previous);
            previous = position;
            if (!flying || delta.lengthSqr() > 64) {
                crossingTicks = 0;
                stillTicks = 0;
                return state = flying ? HOVER : GROUND;
            }
            double speed = delta.horizontalDistance() / Math.max(.01, flyingSpeed / .09);
            // Network moves can arrive in batches. A lone empty tick must not restart the full-body takeoff clip.
            boolean moving = speed >= (state == HOVER || state == GROUND ? .18 : .12)
                    || Math.abs(delta.y) > .025;
            stillTicks = moving ? 0 : Math.min(5, stillTicks + 1);
            if (state == FAST) {
                crossingTicks = speed < 1.30 ? crossingTicks + 1 : 0;
                if (crossingTicks < 5) return FAST;
                crossingTicks = 0;
            } else {
                crossingTicks = speed >= 1.55 ? crossingTicks + 1 : 0;
                if (crossingTicks >= 4) {
                    crossingTicks = 0;
                    return state = FAST;
                }
            }
            boolean coasting = (state == SLOW || state == FAST) && stillTicks < 5;
            return state = moving || coasting ? SLOW : HOVER;
        }
    }
}
