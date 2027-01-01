package org.academy.addon.client.animation;

import org.academy.addon.common.darkmatter.skills.lv5.SixWingFlightState;
import org.academy.api.client.animation.MotionCurves;
import org.academy.api.client.animation.WingFlightAnimationTimeline;

public final class SixWingMotion {
    private static final int UPPER_WING_ROOT = 3;
    private static final float[] PERIOD = {48, 27, 22, 34};
    private static final float[][] AMPLITUDE = {{2.5f, 2, 1.2f}, {18, 14, 10}, {23, 18, 13}, {10, 8, 6}};
    private static final float[][] SWEEP = {{0, 0, 0}, {7, 5, 10}, {12, 9, 16}, {16, 12, 20}};
    private static final float[][] ELEVATION = {{0, 0, 0}, {0, 0, 8}, {0, 0, 3}, {-3, 0, -4}};
    private static final float[] DELAY = {0, .075f, .16f}, GAIN = {1, .36f, .20f};
    private static final float[] RETURN_FOLD = {0, 19, 24, 15};
    private static final float[] NORMAL_KEYS = {0, .12f, .38f, .54f, .78f, 1}, NORMAL_VALUES = {.85f, 1, -.9f, -1, .28f, .85f};
    private static final float[] FAST_KEYS = {0, .39f, .51f, .69f, .79f, 1}, FAST_VALUES = {0, 0, .68f, -1, -.86f, 0};
    private static final float[] RECOVERY_KEYS = {0, .38f, .60f, .77f, 1}, RECOVERY = {0, 0, .8f, 1, 0};
    private static final float[] FAST_RECOVERY_KEYS = {0, .69f, .82f, .90f, 1};
    private final float[] weights = new float[4], from = new float[4];
    private SixWingFlightState target = SixWingFlightState.GROUND;
    private double last, phase, changed;
    private float opening;
    private float lowerClearance;
    private double struck = -1000;

    public SixWingMotion(double now) {
        weights[0] = from[0] = 1;
        changed = last = now;
    }

    private static float curve(double phase, float[] keys, float[] values) {
        int i = 1;
        while (phase > keys[i]) i++;
        double f = (phase - keys[i - 1]) / (keys[i] - keys[i - 1]);
        return values[i - 1] + (values[i] - values[i - 1]) * (float) ((1 - Math.cos(Math.PI * f)) * .5);
    }

    public void strike(double now) {
        struck = now;
    }

    public Frame sample(double now, boolean enabled, SixWingFlightState mode, boolean groundUnderWings,
                        WingFlightAnimationTimeline.Playback body) {
        double dt = Math.max(0, now - last);
        last = now;
        float clearanceTarget = groundUnderWings ? 1 : 0;
        lowerClearance += Math.clamp(clearanceTarget - lowerClearance, (float) -dt / 8, (float) dt / 8);
        if (mode != target) {
            System.arraycopy(weights, 0, from, 0, 4);
            changed = now;
            target = mode;
        }
        float blend = MotionCurves.smoothStep((float) (now - changed) / (mode == SixWingFlightState.FAST ? 20 : 10));
        double rate = 0;
        for (int i = 0; i < 4; i++) {
            weights[i] = from[i] * (1 - blend) + (i == mode.ordinal() ? blend : 0);
            rate += weights[i] / PERIOD[i];
        }
        phase = (phase + dt * rate) % 1;
        opening = Math.clamp(opening + (float) dt * (enabled ? 1f / 13 : -1f / 6), 0, 1);
        float impulse = (float) Math.sin(Math.PI * Math.clamp((now - struck) / 6, 0, 1));
        float surge = 0;
        if (body.phase() == WingFlightAnimationTimeline.Phase.START_FLYING_FAST) {
            surge = (float) Math.sin(Math.PI * Math.clamp((body.elapsedSeconds() - .55) / .35, 0, 1));
        }
        float[] sweep = new float[9], elevation = new float[9], twist = new float[9];
        elevation[UPPER_WING_ROOT] = 10;

        double lean = Math.toRadians(20 * weights[2] + 72.5f * weights[3]);
        float liftRoll = (float) Math.cos(lean), liftYaw = (float) Math.sin(lean);
        for (int pair = 0; pair < 3; pair++) {
            float spread = MotionCurves.smoothStep((opening - pair * .07f) / (1 - pair * .07f));
            for (int joint = 0; joint < 3; joint++) {
                int k = pair * 3 + joint;
                double t = phase - .07 * pair - DELAY[joint];
                t -= Math.floor(t);
                for (int m = 0; m < 4; m++) {
                    float wave = m == 0 ? (float) Math.cos(2 * Math.PI * t) :
                            m == 3 ? curve(t, FAST_KEYS, FAST_VALUES) : curve(t, NORMAL_KEYS, NORMAL_VALUES);
                    float stroke = AMPLITUDE[m][pair] * GAIN[joint] * wave;
                    float recovery = m == 0 ? 0 : curve(t, m == 3 ? FAST_RECOVERY_KEYS : RECOVERY_KEYS, RECOVERY);
                    float fold = RETURN_FOLD[m] * recovery;
                    elevation[k] += weights[m] * (stroke * liftRoll + (joint == 0 ? ELEVATION[m][pair] : 0));
                    sweep[k] += weights[m] * (stroke * liftYaw + (joint == 0 ? SWEEP[m][pair] : joint == 1 ? fold : fold * .55f));

                    if (m == 3 && joint == 2) sweep[k] -= weights[m] * (25 + fold * .9f);
                    twist[k] += weights[m] * recovery * (joint == 0 ? 4 : joint == 1 ? 10 : 16);
                }
                if (pair == 2 && joint == 0) {
                    elevation[k] += 34 * weights[0] * lowerClearance;
                }
                elevation[k] = elevation[k] * spread - (surge * 9 + impulse * 7) * GAIN[joint] * spread;
                sweep[k] = (joint == 0 ? 78 : 6) * (1 - spread) + sweep[k] * spread;
                twist[k] *= spread;
            }
        }
        return new Frame(opening, sweep, elevation, twist);
    }

    public record Frame(float opening, float[] sweep, float[] elevation, float[] twist) {
    }
}
