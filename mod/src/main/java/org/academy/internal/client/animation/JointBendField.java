package org.academy.internal.client.animation;

import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class JointBendField {
    public static final float MAX_ELBOW_BEND_RAD = 125.0f * Mth.DEG_TO_RAD;
    public static final float MAX_KNEE_BEND_RAD = 115.0f * Mth.DEG_TO_RAD;
    public static final float MAX_FOREARM_TWIST_RAD = 85.0f * Mth.DEG_TO_RAD;

    public static final float ARM_MIN_Y = -2.0f;
    public static final float ARM_MAX_Y = 10.0f;

    public static final float ARM_BAND_START = 1.0f;
    public static final float ARM_BAND_END = 7.0f;

    public static final float LEG_MIN_Y = 0.0f;
    public static final float LEG_MAX_Y = 12.0f;

    public static final float LEG_BAND_START = 3.0f;
    public static final float LEG_BAND_END = 9.0f;

    public static final float SPINE_MIN_Y = 0.0f;
    public static final float SPINE_MAX_Y = 12.0f;
    public static final float SPINE_BAND_TOP = 4.5f;
    public static final float SPINE_BAND_BOTTOM = 9.5f;

    private static final float INNER_GUARD_RADIUS = 2.45f;

    private static final int LUT_SAMPLES = 24;
    private static final float ACTIVE_EPS = 1.0e-3f;

    public enum Mode {
        ARM,
        LEG,
        SPINE
    }

    private final Mode mode;
    private final boolean active;

    private final float bendRad;
    private final float twistRad;
    private final float bandStartY;
    private final float bandEndY;

    private final float waistPitchRad;
    private final float waistYawRad;
    private final float waistRollRad;

    private final float[] lutX;
    private final float[] lutY;
    private final float[] lutZ;

    private JointBendField(
            Mode mode,
            float bendRad,
            float twistRad,
            float bandStartY,
            float bandEndY,
            float waistPitchRad,
            float waistYawRad,
            float waistRollRad
    ) {
        this.mode = mode;
        this.bendRad = bendRad;
        this.twistRad = twistRad;
        this.bandStartY = bandStartY;
        this.bandEndY = bandEndY;
        this.waistPitchRad = waistPitchRad;
        this.waistYawRad = waistYawRad;
        this.waistRollRad = waistRollRad;

        boolean nonZero = mode == Mode.SPINE
                ? (Math.abs(waistPitchRad) > ACTIVE_EPS
                || Math.abs(waistYawRad) > ACTIVE_EPS
                || Math.abs(waistRollRad) > ACTIVE_EPS)
                : (Math.abs(bendRad) > ACTIVE_EPS || Math.abs(twistRad) > ACTIVE_EPS);
        this.active = nonZero;

        this.lutX = new float[LUT_SAMPLES + 1];
        this.lutY = new float[LUT_SAMPLES + 1];
        this.lutZ = new float[LUT_SAMPLES + 1];

        if (nonZero) {
            if (mode == Mode.SPINE) {
                buildSpineLut();
            } else {
                buildLimbLut();
            }
        }
    }

    public static JointBendField arm(float elbowBendRad, float forearmTwistRad) {
        float clampedBend = Math.clamp(elbowBendRad, 0.0f, MAX_ELBOW_BEND_RAD);
        float clampedTwist = Math.clamp(forearmTwistRad, -MAX_FOREARM_TWIST_RAD, MAX_FOREARM_TWIST_RAD);
        return new JointBendField(Mode.ARM, -clampedBend, clampedTwist, ARM_BAND_START, ARM_BAND_END, 0.0f, 0.0f, 0.0f);
    }

    public static JointBendField leg(float kneeBendRad) {
        float clampedBend = Math.clamp(kneeBendRad, 0.0f, MAX_KNEE_BEND_RAD);
        return new JointBendField(Mode.LEG, clampedBend, 0.0f, LEG_BAND_START, LEG_BAND_END, 0.0f, 0.0f, 0.0f);
    }

    public static JointBendField spine(float waistPitchRad, float waistYawRad, float waistRollRad) {
        return new JointBendField(Mode.SPINE, 0.0f, 0.0f, SPINE_BAND_TOP, SPINE_BAND_BOTTOM,
                waistPitchRad, waistYawRad, waistRollRad);
    }

    public Mode mode() {
        return mode;
    }

    public boolean isActive() {
        return active;
    }

    public float signedBendRad() {
        return bendRad;
    }

    public float bendMagnitudeRad() {
        return Math.abs(bendRad);
    }

    public float forearmTwistRad() {
        return twistRad;
    }

    public float waistPitchRad() {
        return waistPitchRad;
    }

    public float waistYawRad() {
        return waistYawRad;
    }

    public float waistRollRad() {
        return waistRollRad;
    }

    private void buildLimbLut() {
        float cy = bandStartY;
        float cz = 0.0f;
        lutX[0] = 0.0f;
        lutY[0] = cy;
        lutZ[0] = cz;
        float baseDs = (bandEndY - bandStartY) / LUT_SAMPLES;
        float prevW = 0.0f;
        for (int i = 1; i <= LUT_SAMPLES; i++) {
            float uEnd = (float) i / LUT_SAMPLES;
            float wEnd = smoothStep(uEnd);
            float dTheta = Math.abs(bendRad) * (wEnd - prevW);
            float uMid = (i - 0.5f) / LUT_SAMPLES;
            float theta = bendRad * smoothStep(uMid);

            float ds = baseDs + INNER_GUARD_RADIUS * dTheta * 0.42f;
            cy += Mth.cos(theta) * ds;
            cz += Mth.sin(theta) * ds;
            lutX[i] = 0.0f;
            lutY[i] = cy;
            lutZ[i] = cz;
            prevW = wEnd;
        }
    }

    private void buildSpineLut() {

        float cx = 0.0f;
        float cy = bandEndY;
        float cz = 0.0f;
        lutX[0] = cx;
        lutY[0] = cy;
        lutZ[0] = cz;
        float baseDs = (bandEndY - bandStartY) / LUT_SAMPLES;
        float maxAng = Math.max(Math.abs(waistPitchRad), Math.abs(waistRollRad));
        float prevW = 0.0f;
        Vector3f step = new Vector3f();
        Quaternionf q = new Quaternionf();
        for (int i = 1; i <= LUT_SAMPLES; i++) {
            float uEnd = (float) i / LUT_SAMPLES;
            float wEnd = smoothStep(uEnd);
            float dTheta = maxAng * (wEnd - prevW);
            float uMid = (i - 0.5f) / LUT_SAMPLES;
            float w = smoothStep(uMid);
            float ds = baseDs + 1.15f * dTheta;
            q.rotationZYX(waistRollRad * w, waistYawRad * w, waistPitchRad * w);
            q.transform(step.set(0.0f, -ds, 0.0f));
            cx += step.x;
            cy += step.y;
            cz += step.z;
            lutX[i] = cx;
            lutY[i] = cy;
            lutZ[i] = cz;
            prevW = wEnd;
        }
    }

    public Vector3f deformPoint(float x, float y, float z, float centerX, float centerZ, Vector3f out) {
        if (!active) {
            return out.set(x, y, z);
        }
        if (mode == Mode.SPINE) {
            return deformSpinePoint(x, y, z, out);
        }
        return deformLimbPoint(x, y, z, centerX, centerZ, out);
    }

    public Vector3f deformNormal(float nx, float ny, float nz, float y, Vector3f out) {
        if (!active) {
            return out.set(nx, ny, nz);
        }
        if (mode == Mode.SPINE) {
            float w = spineWeightAt(y);
            if (w <= 1.0e-5f) {
                return out.set(nx, ny, nz);
            }
            Quaternionf q = new Quaternionf().rotationZYX(waistRollRad * w, waistYawRad * w, waistPitchRad * w);
            q.transform(out.set(nx, ny, nz));
            return out.normalize();
        }
        float theta = limbBendAngleAt(y);
        float twist = armTwistAngleAt(y);
        float tx = nx;
        float tz = nz;
        if (Math.abs(twist) > 1.0e-5f) {
            float ct = Mth.cos(twist);
            float st = Mth.sin(twist);
            tx = nx * ct + nz * st;
            tz = -nx * st + nz * ct;
        }
        float cb = Mth.cos(theta);
        float sb = Mth.sin(theta);
        float ry = ny * cb - tz * sb;
        float rz = ny * sb + tz * cb;
        return out.set(tx, ry, rz).normalize();
    }

    private Vector3f deformLimbPoint(float x, float y, float z, float centerX, float centerZ, Vector3f out) {
        float dx = x - centerX;
        float dz = z - centerZ;

        float twist = armTwistAngleAt(y);
        float tx = dx;
        float tz = dz;
        if (Math.abs(twist) > 1.0e-5f) {
            float ct = Mth.cos(twist);
            float st = Mth.sin(twist);
            tx = dx * ct + dz * st;
            tz = -dx * st + dz * ct;
        }

        float cy;
        float cz;
        float theta;
        float bandWeight;
        if (y <= bandStartY) {
            cy = y;
            cz = 0.0f;
            theta = 0.0f;
            bandWeight = 0.0f;
        } else if (y >= bandEndY) {
            float rem = y - bandEndY;
            theta = bendRad;
            cy = lutY[LUT_SAMPLES] + Mth.cos(theta) * rem;
            cz = lutZ[LUT_SAMPLES] + Mth.sin(theta) * rem;
            bandWeight = 1.0f;
        } else {
            float u = (y - bandStartY) / (bandEndY - bandStartY);
            bandWeight = smoothStep(u);
            theta = bendRad * bandWeight;
            float fIdx = u * LUT_SAMPLES;
            int idx = Math.min(LUT_SAMPLES - 1, (int) fIdx);
            float frac = fIdx - idx;
            cy = Mth.lerp(frac, lutY[idx], lutY[idx + 1]);
            cz = Mth.lerp(frac, lutZ[idx], lutZ[idx + 1]);
        }

        float creaseFactor = Mth.sin(bandWeight * Mth.PI);
        if (creaseFactor > 1.0e-4f) {
            boolean innerSide = (bendRad < 0.0f && tz < 0.0f) || (bendRad > 0.0f && tz > 0.0f);
            if (innerSide) {
                float bendRatio = Math.min(1.0f, Math.abs(bendRad) / MAX_ELBOW_BEND_RAD);
                float compress = 1.0f - Math.min(0.42f, 0.36f * bendRatio) * creaseFactor;
                tz *= compress;
            }
        }

        float cb = Mth.cos(theta);
        float sb = Mth.sin(theta);
        return out.set(
                centerX + tx,
                cy - tz * sb,
                centerZ + cz + tz * cb
        );
    }

    private Vector3f deformSpinePoint(float x, float y, float z, Vector3f out) {
        if (y >= bandEndY) {
            return out.set(x, y, z);
        }
        if (y <= bandStartY) {
            float remUp = bandStartY - y;
            Quaternionf qTop = new Quaternionf().rotationZYX(waistRollRad, waistYawRad, waistPitchRad);
            Vector3f offset = qTop.transform(new Vector3f(x, -remUp, z));
            return out.set(
                    lutX[LUT_SAMPLES] + offset.x,
                    lutY[LUT_SAMPLES] + offset.y,
                    lutZ[LUT_SAMPLES] + offset.z
            );
        }
        float u = (bandEndY - y) / (bandEndY - bandStartY);
        float w = smoothStep(u);
        float fIdx = u * LUT_SAMPLES;
        int idx = Math.min(LUT_SAMPLES - 1, (int) fIdx);
        float frac = fIdx - idx;
        float cx = Mth.lerp(frac, lutX[idx], lutX[idx + 1]);
        float cy = Mth.lerp(frac, lutY[idx], lutY[idx + 1]);
        float cz = Mth.lerp(frac, lutZ[idx], lutZ[idx + 1]);
        Quaternionf q = new Quaternionf().rotationZYX(waistRollRad * w, waistYawRad * w, waistPitchRad * w);
        Vector3f offset = q.transform(new Vector3f(x, 0.0f, z));
        return out.set(cx + offset.x, cy + offset.y, cz + offset.z);
    }

    public void evaluateSpineAttachment(float x, float y, float z, Vector3f outPos, Quaternionf outRot) {
        if (!active || mode != Mode.SPINE) {
            outPos.set(x, y, z);
            outRot.identity();
            return;
        }
        deformSpinePoint(x, y, z, outPos);
        float w = spineWeightAt(y);
        outRot.rotationZYX(waistRollRad * w, waistYawRad * w, waistPitchRad * w);
    }

    public Matrix4f computeWristDeltaMatrix(float wristY, float twistPivotX) {
        Matrix4f m = new Matrix4f();
        if (!active || mode != Mode.ARM) {
            return m;
        }
        Vector3f tip = deformLimbPoint(twistPivotX, wristY, 0.0f, twistPivotX, 0.0f, new Vector3f());
        float inv16 = 1.0f / 16.0f;
        m.translation(tip.x * inv16, tip.y * inv16, tip.z * inv16);
        m.rotateX(bendRad);
        if (Math.abs(twistRad) > 1.0e-5f) {
            m.rotateY(twistRad);
        }
        m.translate(-twistPivotX * inv16, -wristY * inv16, 0.0f);
        return m;
    }

    public Matrix4f computeWristDeltaMatrix(float wristY) {
        return computeWristDeltaMatrix(wristY, 0.0f);
    }

    public static float computeRenderedLegVerticalDrop(
            float hipXRot,
            float hipYRot,
            float hipZRot,
            JointBendField legBend
    ) {
        Vector3f localSole = legBend.deformPoint(0.0f, LEG_MAX_Y, 0.0f, 0.0f, 0.0f, new Vector3f());
        Quaternionf qHip = new Quaternionf().rotationZYX(hipZRot, hipYRot, hipXRot);
        qHip.transform(localSole);
        return localSole.y;
    }

    private float limbBendAngleAt(float y) {
        if (y <= bandStartY) return 0.0f;
        if (y >= bandEndY) return bendRad;
        float u = (y - bandStartY) / (bandEndY - bandStartY);
        return bendRad * smoothStep(u);
    }

    private float armTwistAngleAt(float y) {
        if (mode != Mode.ARM || Math.abs(twistRad) <= 1.0e-5f) return 0.0f;
        float u = Math.clamp((y - 2.5f) / 7.5f, 0.0f, 1.0f);
        return twistRad * smoothStep(u);
    }

    private float spineWeightAt(float y) {
        if (y >= bandEndY) return 0.0f;
        if (y <= bandStartY) return 1.0f;
        return smoothStep((bandEndY - y) / (bandEndY - bandStartY));
    }

    private static float smoothStep(float t) {
        float x = Math.clamp(t, 0.0f, 1.0f);
        return x * x * (3.0f - 2.0f * x);
    }
}
