package org.academy.internal.client.animation;

import net.minecraft.util.Mth;

/**
 * Animation easing curves and critically/under-damped spring helpers inspired by
 * classic animation principles (anticipation, burst overshoot, and natural recovery).
 */
public final class MotionCurves {
    private static final float C1 = 1.70158f;
    private static final float C3 = C1 + 1.0f;

    private MotionCurves() {
    }

    public static float clamp01(float t) {
        return Mth.clamp(t, 0.0f, 1.0f);
    }

    public static float smoothStep(float t) {
        float x = clamp01(t);
        return x * x * (3.0f - 2.0f * x);
    }

    public static float smootherStep(float t) {
        float x = clamp01(t);
        return x * x * x * (x * (x * 6.0f - 15.0f) + 10.0f);
    }

    public static float easeOutCubic(float t) {
        float x = 1.0f - clamp01(t);
        return 1.0f - x * x * x;
    }

    public static float easeInCubic(float t) {
        float x = clamp01(t);
        return x * x * x;
    }

    public static float easeInOutCubic(float t) {
        float x = clamp01(t);
        return x < 0.5f ? 4.0f * x * x * x : 1.0f - (float) Math.pow(-2.0f * x + 2.0f, 3.0) * 0.5f;
    }

    public static float easeOutExpo(float t) {
        float x = clamp01(t);
        return x >= 1.0f ? 1.0f : 1.0f - (float) Math.pow(2.0, -10.0 * x);
    }

    /** Pulls slightly negative before accelerating forward (anticipation wind-up). */
    public static float easeInBack(float t) {
        float x = clamp01(t);
        return C3 * x * x * x - C1 * x * x;
    }

    /** Overshoots 1.0 slightly then settles cleanly (follow-through settle). */
    public static float easeOutBack(float t, float overshoot) {
        float x = clamp01(t) - 1.0f;
        float c1 = Math.max(0.0f, overshoot);
        float c3 = c1 + 1.0f;
        return 1.0f + c3 * x * x * x + c1 * x * x;
    }

    /**
     * Evaluates a 3-phase one-shot kinetic envelope:
     * <ul>
     *   <li>{@code [0, anticEnd]}: pulls negative to {@code -anticDepth} (wind-up)</li>
     *   <li>{@code [anticEnd, peakEnd]}: surges rapidly to {@code +1.0 + overshoot}</li>
     *   <li>{@code [peakEnd, settleEnd]}: rebounds to {@code +1.0} hold plateau</li>
     *   <li>{@code [settleEnd, 1.0]}: eases smoothly back to {@code 0.0}</li>
     * </ul>
     */
    public static float kineticBurst(
            float t,
            float anticEnd,
            float peakEnd,
            float settleEnd,
            float anticDepth,
            float overshoot
    ) {
        float x = clamp01(t);
        if (x < anticEnd && anticEnd > 1e-4f) {
            float u = x / anticEnd;
            return -anticDepth * Mth.sin(u * Mth.HALF_PI);
        }
        if (x < peakEnd && peakEnd > anticEnd) {
            float u = (x - anticEnd) / (peakEnd - anticEnd);
            return Mth.lerp(easeOutExpo(u), -anticDepth, 1.0f + overshoot);
        }
        if (x < settleEnd && settleEnd > peakEnd) {
            float u = (x - peakEnd) / (settleEnd - peakEnd);
            return Mth.lerp(smoothStep(u), 1.0f + overshoot, 0.92f);
        }
        float tail = Math.max(1e-4f, 1.0f - settleEnd);
        float u = (x - settleEnd) / tail;
        return 0.92f * (1.0f - easeInOutCubic(u));
    }

    /** Organic dual-harmonic tension tremor scaling smoothly with charge progress. */
    public static float tensionTremor(float timeSeconds, float chargeProgress) {
        float c = clamp01(chargeProgress);
        if (c <= 0.05f) return 0.0f;
        float strength = c * c;
        return strength * (0.65f * Mth.sin(timeSeconds * 31.0f) + 0.35f * Mth.sin(timeSeconds * 47.0f + 1.3f));
    }

    /** Subtle breathing rhythm for sustained/channeled stances. */
    public static float breathWave(float timeSeconds, float speedHz) {
        return Mth.sin(timeSeconds * Mth.TWO_PI * speedHz);
    }

    /** Second-order damped spring for smooth first-person and camera recovery. */
    public static final class DampedSpring {
        private float value;
        private float velocity;

        public float value() {
            return value;
        }

        public void impulse(float deltaVelocity) {
            if (Float.isFinite(deltaVelocity)) {
                velocity += deltaVelocity;
            }
        }

        public void reset() {
            value = 0.0f;
            velocity = 0.0f;
        }

        public float step(float target, float dtSeconds, float stiffness, float damping, float maxAbs) {
            if (!Float.isFinite(dtSeconds) || dtSeconds <= 0.0f) return value;
            float dt = Math.min(dtSeconds, 0.05f);
            // Sub-step once for stability even at low FPS.
            int steps = dt > 0.02f ? 2 : 1;
            float h = dt / steps;
            for (int i = 0; i < steps; i++) {
                float accel = stiffness * (target - value) - damping * velocity;
                velocity += accel * h;
                value += velocity * h;
            }
            if (Math.abs(value) > maxAbs) {
                value = Math.copySign(maxAbs, value);
                velocity *= 0.25f;
            }
            if (Math.abs(target - value) < 1e-4f && Math.abs(velocity) < 1e-4f) {
                value = target;
                velocity = 0.0f;
            }
            return value;
        }
    }
}
