package org.academy.internal.client.animation;

import net.minecraft.util.Mth;
import org.academy.api.client.animation.MotionCurves;
import org.academy.api.common.ability.SkillCastPoseId;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

public final class CastPoseChoreography {
    private static final float D2R = Mth.DEG_TO_RAD;

    private CastPoseChoreography() {
    }

    public static void evaluate(
            SkillCastPoseId pose,
            float u,
            float elapsedSec,
            float chargeProgress,
            float rollRadians,
            KinematicPlayerRig.PoseTarget out
    ) {
        evaluate(pose, u, elapsedSec, chargeProgress, rollRadians, 0.0f, 0.0f, 1.0f, false, out);
    }

    public static void evaluate(
            SkillCastPoseId pose,
            float u,
            float elapsedSec,
            float chargeProgress,
            float rollRadians,
            float forwardX,
            float forwardY,
            float forwardZ,
            boolean leftHanded,
            KinematicPlayerRig.PoseTarget out
    ) {
        out.reset();
        float c = MotionCurves.clamp01(chargeProgress);
        float tremor = MotionCurves.tensionTremor(elapsedSec, c);
        float breath = MotionCurves.breathWave(elapsedSec, 0.85f);

        switch (pose) {

            case ELECTRO_COIN_CHARGE -> {

                float tension = 0.35f + 0.65f * MotionCurves.easeOutCubic(c);
                out.pelvisY = 0.90f + 0.60f * tension;
                out.torsoPitch = (6.0f + 3.0f * tension + breath * 1.2f) * D2R;
                out.torsoYaw = (16.0f + 8.0f * tension) * D2R;
                out.torsoRoll = (-3.0f - 1.5f * tension) * D2R;
                out.headLookStabilize = 0.90f;

                out.rightArmX = (-86.0f - 4.0f * tension + tremor * 2.0f) * D2R;
                out.rightArmY = (-12.0f - 5.0f * tension) * D2R;
                out.rightArmZ = (8.0f + tremor * 1.5f) * D2R;
                out.rightElbowBend = (16.0f + 6.0f * tension) * D2R;
                out.rightForearmTwist = (-18.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-32.0f - 8.0f * tension + breath * 2.2f) * D2R;
                out.leftArmY = (-24.0f - 6.0f * tension) * D2R;
                out.leftArmZ = (-18.0f - 4.0f * tension) * D2R;
                out.leftElbowBend = (74.0f + 10.0f * tension) * D2R;
                out.leftForearmTwist = (20.0f) * D2R;
                out.leftArmWeight = 0.94f;

                out.leftLegX = (-24.0f - 5.0f * tension) * D2R;
                out.leftLegZ = (-6.0f) * D2R;
                out.leftKneeBend = (30.0f + 8.0f * tension) * D2R;
                out.rightLegX = (18.0f + 4.0f * tension) * D2R;
                out.rightLegZ = (7.0f) * D2R;
                out.rightKneeBend = (16.0f + 6.0f * tension) * D2R;
                out.legWeight = 0.88f;
            }
            case ELECTRO_RAILGUN_FIRE -> {

                float kick = MotionCurves.kineticBurst(u, 0.08f, 0.24f, 0.58f, 0.14f, 0.22f);
                float follow = MotionCurves.smoothStep(Math.clamp((u - 0.12f) / 0.35f, 0.0f, 1.0f))
                        * (1.0f - MotionCurves.easeInCubic(Math.clamp((u - 0.52f) / 0.48f, 0.0f, 1.0f)));
                float posKick = Math.max(0.0f, kick);
                out.pelvisZ = kick;
                out.pelvisY = 0.9f * posKick;
                out.torsoPitch = (-10.0f * kick + 4.0f * (1.0f - follow)) * D2R;
                out.torsoYaw = (20.0f - 12.0f * kick) * D2R;
                out.torsoRoll = (-5.0f * kick) * D2R;

                out.rightArmX = (-88.0f - 26.0f * kick) * D2R;
                out.rightArmY = (-14.0f + 10.0f * kick) * D2R;
                out.rightArmZ = (8.0f + 12.0f * kick) * D2R;
                out.rightElbowBend = (10.0f + 26.0f * posKick) * D2R;
                out.rightForearmTwist = (-16.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (14.0f * kick - 20.0f * (1.0f - follow)) * D2R;
                out.leftArmY = (-14.0f) * D2R;
                out.leftArmZ = (-18.0f - 10.0f * kick) * D2R;
                out.leftElbowBend = (48.0f - 12.0f * posKick) * D2R;
                out.leftArmWeight = 0.86f;

                out.leftLegX = (-26.0f * posKick) * D2R;
                out.leftKneeBend = (38.0f * posKick) * D2R;
                out.rightLegX = (22.0f * posKick) * D2R;
                out.rightKneeBend = (22.0f * posKick) * D2R;
                out.legWeight = 0.84f;
            }
            case ELECTRO_ARC_SNAP -> {

                float k = MotionCurves.kineticBurst(u, 0.14f, 0.34f, 0.64f, 0.22f, 0.12f);
                float phase = Math.clamp((k + 0.22f) / 1.34f, 0.0f, 1.0f);
                out.torsoPitch = (4.0f * k) * D2R;
                out.torsoYaw = (-14.0f * k) * D2R;

                out.rightArmX = Mth.lerp(phase, -28.0f, -92.0f) * D2R;
                out.rightArmY = (12.0f * k) * D2R;
                out.rightArmZ = (10.0f + 8.0f * Math.max(0.0f, k)) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 62.0f, 14.0f) * D2R;
                out.rightForearmTwist = (-16.0f * phase) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (14.0f * k) * D2R;
                out.leftArmZ = (-12.0f * Math.abs(k)) * D2R;
                out.leftElbowBend = (28.0f) * D2R;
                out.leftArmWeight = 0.62f;
            }
            case ELECTRO_SPEAR_THRUST -> {

                float k = MotionCurves.kineticBurst(u, 0.20f, 0.40f, 0.68f, 0.32f, 0.16f);
                float phase = Math.clamp((k + 0.32f) / 1.48f, 0.0f, 1.0f);
                float posK = Math.max(0.0f, k);
                out.pelvisZ = -1.2f * k;
                out.pelvisY = 1.2f * posK;
                out.torsoPitch = (12.0f * k) * D2R;
                out.torsoYaw = (-24.0f * k) * D2R;
                out.torsoRoll = (4.0f * k) * D2R;

                out.rightArmX = Mth.lerp(phase, -30.0f, -96.0f) * D2R;
                out.rightArmY = Mth.lerp(phase, 22.0f, -14.0f) * D2R;
                out.rightArmZ = (14.0f + 8.0f * Math.abs(k)) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 78.0f, 12.0f) * D2R;
                out.rightForearmTwist = (-24.0f * phase) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = Mth.lerp(phase, -22.0f, 26.0f) * D2R;
                out.leftArmZ = (-18.0f * posK - 8.0f) * D2R;
                out.leftElbowBend = Mth.lerp(phase, 54.0f, 34.0f) * D2R;
                out.leftArmWeight = 0.85f;

                out.leftLegX = (-28.0f * posK) * D2R;
                out.leftKneeBend = (42.0f * posK) * D2R;
                out.rightLegX = (22.0f * posK) * D2R;
                out.rightKneeBend = (20.0f * posK) * D2R;
                out.legWeight = 0.88f;
            }
            case ELECTRO_NOVA_BURST -> {

                float k = MotionCurves.kineticBurst(u, 0.22f, 0.44f, 0.72f, 0.45f, 0.15f);
                float phase = Math.clamp((k + 0.45f) / 1.60f, 0.0f, 1.0f);
                float posK = Math.max(0.0f, k);
                out.pelvisY = Mth.lerp(phase, 2.2f, 0.3f);
                out.torsoPitch = (-14.0f * k) * D2R;
                out.headPitchAdd = (-8.0f * posK) * D2R;

                out.rightArmX = Mth.lerp(phase, -62.0f, -38.0f) * D2R;
                out.rightArmY = Mth.lerp(phase, -34.0f, 24.0f) * D2R;
                out.rightArmZ = Mth.lerp(phase, 10.0f, 70.0f) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 84.0f, 20.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = Mth.lerp(phase, -62.0f, -38.0f) * D2R;
                out.leftArmY = Mth.lerp(phase, 34.0f, -24.0f) * D2R;
                out.leftArmZ = Mth.lerp(phase, -10.0f, -70.0f) * D2R;
                out.leftElbowBend = Mth.lerp(phase, 84.0f, 20.0f) * D2R;
                out.leftArmWeight = 1.0f;

                out.rightLegZ = (10.0f * posK) * D2R;
                out.leftLegZ = (-10.0f * posK) * D2R;
                out.rightKneeBend = Mth.lerp(phase, 38.0f, 16.0f) * D2R;
                out.leftKneeBend = Mth.lerp(phase, 38.0f, 16.0f) * D2R;
                out.legWeight = 0.78f;
            }
            case ELECTRO_SKY_CALL -> {

                float raise = MotionCurves.smoothStep(Math.clamp(u / 0.34f, 0.0f, 1.0f));
                float slam = MotionCurves.easeOutExpo(Math.clamp((u - 0.38f) / 0.24f, 0.0f, 1.0f));
                float fade = 1.0f - MotionCurves.easeInOutCubic(Math.clamp((u - 0.74f) / 0.26f, 0.0f, 1.0f));
                float env = raise * fade;

                out.torsoPitch = Mth.lerp(slam, -10.0f, 12.0f) * env * D2R;
                out.torsoYaw = Mth.lerp(slam, 12.0f, -18.0f) * env * D2R;
                out.headPitchAdd = Mth.lerp(slam, -12.0f, 5.0f) * env * D2R;

                out.rightArmX = Mth.lerp(slam, -152.0f, -62.0f) * env * D2R;
                out.rightArmY = Mth.lerp(slam, 10.0f, -18.0f) * env * D2R;
                out.rightArmZ = Mth.lerp(slam, 22.0f, 12.0f) * env * D2R;
                out.rightElbowBend = Mth.lerp(slam, 36.0f, 16.0f) * env * D2R;
                out.rightArmWeight = env;

                out.leftArmX = Mth.lerp(slam, -18.0f, 22.0f) * env * D2R;
                out.leftArmZ = (-16.0f) * env * D2R;
                out.leftElbowBend = (34.0f) * env * D2R;
                out.leftArmWeight = 0.75f * env;

                out.leftLegX = (-18.0f * slam) * env * D2R;
                out.leftKneeBend = (28.0f * slam) * env * D2R;
                out.rightLegX = (16.0f * slam) * env * D2R;
                out.rightKneeBend = (20.0f * slam) * env * D2R;
                out.legWeight = 0.70f * env;
            }
            case ELECTRO_MAGNET_CHANNEL -> {

                float orbit = MotionCurves.breathWave(elapsedSec, 0.65f);
                float orbit2 = Mth.cos(elapsedSec * Mth.TWO_PI * 0.65f);
                out.torsoPitch = (4.0f + breath * 1.8f) * D2R;
                out.torsoYaw = (-8.0f + orbit * 4.0f) * D2R;

                out.rightArmX = (-72.0f + orbit * 7.0f + tremor * 1.4f) * D2R;
                out.rightArmY = (-14.0f + orbit2 * 6.0f) * D2R;
                out.rightArmZ = (22.0f + orbit * 5.0f) * D2R;
                out.rightElbowBend = (42.0f + orbit2 * 8.0f) * D2R;
                out.rightForearmTwist = (-16.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-56.0f - orbit * 6.0f) * D2R;
                out.leftArmY = (18.0f - orbit2 * 5.0f) * D2R;
                out.leftArmZ = (-24.0f + orbit * 4.0f) * D2R;
                out.leftElbowBend = (56.0f - orbit2 * 8.0f) * D2R;
                out.leftForearmTwist = (16.0f) * D2R;
                out.leftArmWeight = 0.92f;
            }
            case ELECTRO_BIO_OVERDRIVE -> {

                float k = MotionCurves.kineticBurst(u, 0.24f, 0.48f, 0.76f, 0.40f, 0.14f);
                float phase = Math.clamp((k + 0.40f) / 1.54f, 0.0f, 1.0f);
                float posK = Math.max(0.0f, k);
                out.pelvisY = Mth.lerp(phase, 2.2f, 0.0f);
                out.torsoPitch = (-10.0f * k) * D2R;

                out.rightArmX = Mth.lerp(phase, -36.0f, -60.0f) * D2R;
                out.rightArmZ = (22.0f + 16.0f * posK) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 86.0f, 44.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = Mth.lerp(phase, -36.0f, -60.0f) * D2R;
                out.leftArmZ = (-22.0f - 16.0f * posK) * D2R;
                out.leftElbowBend = Mth.lerp(phase, 86.0f, 44.0f) * D2R;
                out.leftArmWeight = 1.0f;

                out.rightLegZ = 8.0f * posK * D2R;
                out.leftLegZ = -8.0f * posK * D2R;
                out.rightKneeBend = Mth.lerp(phase, 36.0f, 14.0f) * D2R;
                out.leftKneeBend = Mth.lerp(phase, 36.0f, 14.0f) * D2R;
                out.legWeight = 0.75f;
            }

            case TELEPORT_FINGER_LOCK -> {

                out.torsoPitch = (2.5f + breath) * D2R;
                out.torsoYaw = (10.0f) * D2R;
                out.headLookStabilize = 0.92f;

                out.rightArmX = (-84.0f + breath * 1.6f + tremor) * D2R;
                out.rightArmY = (-8.0f) * D2R;
                out.rightArmZ = (6.0f) * D2R;
                out.rightElbowBend = (18.0f) * D2R;
                out.rightForearmTwist = (-12.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-16.0f + breath * 1.5f) * D2R;
                out.leftArmY = (-12.0f) * D2R;
                out.leftArmZ = (-10.0f) * D2R;
                out.leftElbowBend = (32.0f) * D2R;
                out.leftArmWeight = 0.62f;
            }
            case TELEPORT_SNAP_BLINK -> {

                float k = MotionCurves.kineticBurst(u, 0.10f, 0.28f, 0.56f, 0.15f, 0.12f);
                float posK = Math.max(0.0f, k);
                out.pelvisY = 1.6f * posK;
                out.torsoPitch = (10.0f * k) * D2R;
                out.torsoYaw = (-14.0f * k) * D2R;
                out.torsoRoll = (-6.0f * k) * D2R;

                out.rightArmX = (-42.0f * k) * D2R;
                out.rightArmY = (18.0f * k) * D2R;
                out.rightArmZ = (28.0f * posK) * D2R;
                out.rightElbowBend = (36.0f * posK) * D2R;
                out.rightArmWeight = 0.95f;

                out.leftArmX = (22.0f * k) * D2R;
                out.leftArmZ = (-20.0f * posK) * D2R;
                out.leftElbowBend = (30.0f * posK) * D2R;
                out.leftArmWeight = 0.80f;

                out.leftLegX = (-22.0f * posK) * D2R;
                out.leftKneeBend = (38.0f * posK) * D2R;
                out.rightLegX = (20.0f * posK) * D2R;
                out.rightKneeBend = (26.0f * posK) * D2R;
                out.legWeight = 0.78f;
            }
            case TELEPORT_DART_FLICK -> {

                float k = MotionCurves.kineticBurst(u, 0.18f, 0.36f, 0.64f, 0.35f, 0.14f);
                float phase = Math.clamp((k + 0.35f) / 1.49f, 0.0f, 1.0f);
                float posK = Math.max(0.0f, k);
                out.pelvisY = Mth.lerp(phase, 1.0f, 0.5f);
                out.torsoPitch = (6.0f * k) * D2R;
                out.torsoYaw = Mth.lerp(phase, 24.0f, -20.0f) * D2R;

                out.rightArmX = Mth.lerp(phase, -14.0f, -94.0f) * D2R;
                out.rightArmY = Mth.lerp(phase, 22.0f, -14.0f) * D2R;
                out.rightArmZ = Mth.lerp(phase, 24.0f, 12.0f) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 88.0f, 12.0f) * D2R;
                out.rightForearmTwist = Mth.lerp(phase, 24.0f, -24.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = Mth.lerp(phase, -24.0f, 20.0f) * D2R;
                out.leftArmZ = (-16.0f * posK - 10.0f) * D2R;
                out.leftElbowBend = Mth.lerp(phase, 48.0f, 26.0f) * D2R;
                out.leftArmWeight = 0.72f;

                out.leftLegX = (-20.0f * posK) * D2R;
                out.leftKneeBend = (30.0f * posK) * D2R;
                out.rightLegX = (18.0f * posK) * D2R;
                out.rightKneeBend = (22.0f * posK) * D2R;
                out.legWeight = 0.72f;
            }
            case TELEPORT_SPATIAL_SLICE ->
                    evaluatePlaneSyncedSlash(0.0f, 0.0f, 0.0f, 1.0f, u, false, false, leftHanded, out);
            case TELEPORT_COOP_LINK -> {

                float k = MotionCurves.kineticBurst(u, 0.16f, 0.42f, 0.72f, 0.20f, 0.10f);
                float posK = Math.max(0.0f, k);
                out.torsoPitch = (-4.0f * k) * D2R;
                out.rightArmX = (-68.0f * k) * D2R;
                out.rightArmY = (24.0f * k) * D2R;
                out.rightArmZ = (44.0f * posK + 8.0f) * D2R;
                out.rightElbowBend = (42.0f - 20.0f * posK) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-68.0f * k) * D2R;
                out.leftArmY = (-24.0f * k) * D2R;
                out.leftArmZ = (-44.0f * posK - 8.0f) * D2R;
                out.leftElbowBend = (42.0f - 20.0f * posK) * D2R;
                out.leftArmWeight = 1.0f;
            }

            case MELT_PALM_BEAM -> {

                float k = MotionCurves.kineticBurst(u, 0.12f, 0.30f, 0.62f, 0.18f, 0.18f);
                float phase = Math.clamp((k + 0.18f) / 1.36f, 0.0f, 1.0f);
                float posK = Math.max(0.0f, k);
                out.pelvisZ = 0.9f * posK;
                out.torsoPitch = (-8.0f * k) * D2R;
                out.torsoYaw = (-16.0f * k) * D2R;
                out.torsoRoll = (-5.0f * k) * D2R;

                out.rightArmX = Mth.lerp(phase, -36.0f, -98.0f) * D2R;
                out.rightArmY = (12.0f * k) * D2R;
                out.rightArmZ = (14.0f + 10.0f * posK) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 48.0f, 16.0f) * D2R;
                out.rightForearmTwist = (-20.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (18.0f * k) * D2R;
                out.leftArmY = (-14.0f) * D2R;
                out.leftArmZ = (-16.0f) * D2R;
                out.leftElbowBend = (36.0f) * D2R;
                out.leftArmWeight = 0.78f;

                out.leftLegX = (-20.0f * posK) * D2R;
                out.leftKneeBend = (30.0f * posK) * D2R;
                out.rightLegX = (20.0f * posK) * D2R;
                out.rightKneeBend = (20.0f * posK) * D2R;
                out.legWeight = 0.78f;
            }
            case MELT_CANNON_CHARGE -> {

                float tension = 0.45f + 0.55f * MotionCurves.easeOutCubic(c);
                out.pelvisY = 1.4f + 0.7f * tension;
                out.torsoPitch = (10.0f + 4.0f * tension + tremor * 1.4f) * D2R;
                out.torsoYaw = (18.0f + 6.0f * tension) * D2R;
                out.torsoRoll = (4.0f) * D2R;

                out.rightArmX = (-86.0f - 4.0f * tension + tremor * 2.2f) * D2R;
                out.rightArmY = (-14.0f) * D2R;
                out.rightArmZ = (10.0f + tremor * 1.4f) * D2R;
                out.rightElbowBend = (14.0f) * D2R;
                out.rightForearmTwist = (-20.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-64.0f - 4.0f * tension + tremor * 1.8f) * D2R;
                out.leftArmY = (-42.0f) * D2R;
                out.leftArmZ = (-4.0f) * D2R;
                out.leftElbowBend = (90.0f + 6.0f * tension) * D2R;
                out.leftForearmTwist = (26.0f) * D2R;
                out.leftArmWeight = 1.0f;

                out.leftLegX = (-28.0f) * D2R;
                out.leftKneeBend = (42.0f) * D2R;
                out.rightLegX = (24.0f) * D2R;
                out.rightKneeBend = (28.0f) * D2R;
                out.legWeight = 0.92f;
            }
            case MELT_SHIELD_WALL -> {

                out.pelvisY = 1.2f;
                out.torsoPitch = (8.0f + breath * 1.5f) * D2R;
                out.torsoYaw = (10.0f) * D2R;

                out.rightArmX = (-68.0f + breath * 2.0f) * D2R;
                out.rightArmY = (-24.0f) * D2R;
                out.rightArmZ = (26.0f) * D2R;
                out.rightElbowBend = (62.0f) * D2R;
                out.rightForearmTwist = (24.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-68.0f + breath * 2.0f) * D2R;
                out.leftArmY = (24.0f) * D2R;
                out.leftArmZ = (-26.0f) * D2R;
                out.leftElbowBend = (62.0f) * D2R;
                out.leftForearmTwist = (-24.0f) * D2R;
                out.leftArmWeight = 1.0f;

                out.leftLegX = (-20.0f) * D2R;
                out.leftKneeBend = (30.0f) * D2R;
                out.rightLegX = (20.0f) * D2R;
                out.rightKneeBend = (24.0f) * D2R;
                out.legWeight = 0.85f;
            }
            case MELT_JET_DASH -> {

                float k = MotionCurves.kineticBurst(u, 0.10f, 0.30f, 0.66f, 0.12f, 0.12f);
                float posK = Math.max(0.0f, k);
                out.pelvisY = 1.2f * posK;
                out.torsoPitch = (24.0f * posK) * D2R;
                out.headLookStabilize = 0.85f;

                out.rightArmX = (46.0f * k) * D2R;
                out.rightArmZ = (22.0f * posK) * D2R;
                out.rightElbowBend = (26.0f * posK) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (46.0f * k) * D2R;
                out.leftArmZ = (-22.0f * posK) * D2R;
                out.leftElbowBend = (26.0f * posK) * D2R;
                out.leftArmWeight = 1.0f;

                out.leftLegX = (-22.0f * posK) * D2R;
                out.leftKneeBend = (32.0f * posK) * D2R;
                out.rightLegX = (28.0f * posK) * D2R;
                out.rightKneeBend = (34.0f * posK) * D2R;
                out.legWeight = 0.82f;
            }
            case MELT_ZERO_POINT_CUT ->
                    evaluatePlaneSyncedSlash(rollRadians, forwardX, forwardY, forwardZ, u, true, false, leftHanded, out);

            case VECTOR_PALM_SNAP -> {

                float k = MotionCurves.kineticBurst(u, 0.15f, 0.34f, 0.64f, 0.25f, 0.14f);
                float phase = Math.clamp((k + 0.25f) / 1.39f, 0.0f, 1.0f);
                out.torsoPitch = (6.0f * k) * D2R;
                out.torsoYaw = (-20.0f * k) * D2R;
                out.torsoRoll = (-4.0f * k) * D2R;

                out.rightArmX = Mth.lerp(phase, -22.0f, -96.0f) * D2R;
                out.rightArmY = (14.0f * k) * D2R;
                out.rightArmZ = (14.0f + 8.0f * Math.abs(k)) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 72.0f, 12.0f) * D2R;
                out.rightForearmTwist = (-24.0f * phase) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (14.0f * k) * D2R;
                out.leftArmZ = (-12.0f * Math.max(0.0f, k)) * D2R;
                out.leftElbowBend = (26.0f) * D2R;
                out.leftArmWeight = 0.55f;
            }
            case VECTOR_GROUND_STOMP -> {

                float lift = MotionCurves.smoothStep(Math.clamp(u / 0.22f, 0.0f, 1.0f));
                float slam = MotionCurves.easeOutExpo(Math.clamp((u - 0.22f) / 0.16f, 0.0f, 1.0f));
                float recover = 1.0f - MotionCurves.easeInOutCubic(Math.clamp((u - 0.60f) / 0.40f, 0.0f, 1.0f));
                float env = lift * recover;

                out.pelvisY = Mth.lerp(slam, -0.5f, 2.8f) * env;
                out.torsoPitch = Mth.lerp(slam, -8.0f, 22.0f) * env * D2R;
                out.torsoYaw = Mth.lerp(slam, -10.0f, 14.0f) * env * D2R;
                out.torsoRoll = Mth.lerp(slam, -6.0f, 5.0f) * env * D2R;

                out.rightArmX = Mth.lerp(slam, -46.0f, -24.0f) * env * D2R;
                out.rightArmZ = Mth.lerp(slam, 22.0f, 38.0f) * env * D2R;
                out.rightElbowBend = Mth.lerp(slam, 60.0f, 36.0f) * env * D2R;
                out.rightArmWeight = env;

                out.leftArmX = Mth.lerp(slam, -28.0f, 26.0f) * env * D2R;
                out.leftArmZ = Mth.lerp(slam, -20.0f, -36.0f) * env * D2R;
                out.leftElbowBend = Mth.lerp(slam, 48.0f, 34.0f) * env * D2R;
                out.leftArmWeight = env;

                out.rightLegX = Mth.lerp(slam, -68.0f, -30.0f) * env * D2R;
                out.rightKneeBend = Mth.lerp(slam, 96.0f, 52.0f) * env * D2R;
                out.leftLegX = Mth.lerp(slam, 8.0f, 28.0f) * env * D2R;
                out.leftKneeBend = Mth.lerp(slam, 18.0f, 38.0f) * env * D2R;
                out.legWeight = 0.96f * env;
            }
            case VECTOR_CHARGE_BRACE -> {

                float tension = 0.40f + 0.60f * MotionCurves.easeOutCubic(c);
                out.pelvisY = 1.4f + 0.8f * tension;
                out.torsoPitch = (10.0f + 5.0f * tension + breath * 1.5f) * D2R;
                out.torsoYaw = (14.0f + 4.0f * tension) * D2R;

                out.rightArmX = (-60.0f - 10.0f * tension + tremor * 2.0f) * D2R;
                out.rightArmY = (-16.0f) * D2R;
                out.rightArmZ = (24.0f + 8.0f * tension) * D2R;
                out.rightElbowBend = (50.0f + 14.0f * tension) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-34.0f - 8.0f * tension + tremor * 1.4f) * D2R;
                out.leftArmY = (16.0f) * D2R;
                out.leftArmZ = (-22.0f - 6.0f * tension) * D2R;
                out.leftElbowBend = (54.0f + 10.0f * tension) * D2R;
                out.leftArmWeight = 0.90f;

                out.leftLegX = (-24.0f) * D2R;
                out.leftKneeBend = (36.0f) * D2R;
                out.rightLegX = (22.0f) * D2R;
                out.rightKneeBend = (28.0f) * D2R;
                out.legWeight = 0.90f;
            }
            case VECTOR_ABYSS_SEVER ->
                    evaluatePlaneSyncedSlash(-42.0f * D2R, 0.0f, 0.0f, 1.0f, u, true, false, leftHanded, out);
            case VECTOR_WING_SURGE -> {

                float k = MotionCurves.kineticBurst(u, 0.22f, 0.46f, 0.74f, 0.45f, 0.16f);
                float phase = Math.clamp((k + 0.45f) / 1.61f, 0.0f, 1.0f);
                float posK = Math.max(0.0f, k);
                out.pelvisY = Mth.lerp(phase, 1.4f, -0.6f);
                out.torsoPitch = (-18.0f * k) * D2R;
                out.headPitchAdd = (-14.0f * posK) * D2R;

                out.rightArmX = Mth.lerp(phase, -58.0f, 30.0f) * D2R;
                out.rightArmZ = Mth.lerp(phase, 8.0f, 48.0f) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 82.0f, 24.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = Mth.lerp(phase, -58.0f, 30.0f) * D2R;
                out.leftArmZ = Mth.lerp(phase, -8.0f, -48.0f) * D2R;
                out.leftElbowBend = Mth.lerp(phase, 82.0f, 24.0f) * D2R;
                out.leftArmWeight = 1.0f;

                out.rightLegZ = 8.0f * posK * D2R;
                out.leftLegZ = -8.0f * posK * D2R;
                out.rightKneeBend = Mth.lerp(phase, 34.0f, 20.0f) * D2R;
                out.leftKneeBend = Mth.lerp(phase, 34.0f, 20.0f) * D2R;
                out.legWeight = 0.75f;
            }

            case AERO_BREEZE_FLICK -> {

                float k = MotionCurves.kineticBurst(u, 0.16f, 0.38f, 0.68f, 0.25f, 0.12f);
                float phase = Math.clamp((k + 0.25f) / 1.37f, 0.0f, 1.0f);
                out.torsoPitch = (3.5f * k) * D2R;
                out.torsoYaw = Mth.lerp(phase, 16.0f, -18.0f) * D2R;

                out.rightArmX = Mth.lerp(phase, -52.0f, -96.0f) * D2R;
                out.rightArmY = Mth.lerp(phase, -28.0f, 24.0f) * D2R;
                out.rightArmZ = Mth.lerp(phase, 10.0f, 32.0f) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 78.0f, 16.0f) * D2R;
                out.rightForearmTwist = Mth.lerp(phase, 26.0f, -22.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-16.0f) * D2R;
                out.leftArmZ = (-16.0f) * D2R;
                out.leftElbowBend = (32.0f) * D2R;
                out.leftArmWeight = 0.62f;
            }
            case AERO_PALM_PUSH -> {

                float k = MotionCurves.kineticBurst(u, 0.20f, 0.42f, 0.70f, 0.35f, 0.16f);
                float phase = Math.clamp((k + 0.35f) / 1.51f, 0.0f, 1.0f);
                float posK = Math.max(0.0f, k);
                out.pelvisZ = -1.0f * k;
                out.pelvisY = posK;
                out.torsoPitch = (10.0f * k) * D2R;

                out.rightArmX = Mth.lerp(phase, -40.0f, -92.0f) * D2R;
                out.rightArmY = Mth.lerp(phase, -24.0f, 16.0f) * D2R;
                out.rightArmZ = Mth.lerp(phase, 12.0f, 34.0f) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 82.0f, 18.0f) * D2R;
                out.rightForearmTwist = (-18.0f * phase) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = Mth.lerp(phase, -40.0f, -92.0f) * D2R;
                out.leftArmY = Mth.lerp(phase, 24.0f, -16.0f) * D2R;
                out.leftArmZ = Mth.lerp(phase, -12.0f, -34.0f) * D2R;
                out.leftElbowBend = Mth.lerp(phase, 82.0f, 18.0f) * D2R;
                out.leftForearmTwist = (18.0f * phase) * D2R;
                out.leftArmWeight = 1.0f;

                out.leftLegX = (-20.0f * posK) * D2R;
                out.leftKneeBend = (30.0f * posK) * D2R;
                out.rightLegX = (18.0f * posK) * D2R;
                out.rightKneeBend = (22.0f * posK) * D2R;
                out.legWeight = 0.82f;
            }
            case AERO_VORTEX_WEAVE -> {

                float swirl = MotionCurves.breathWave(elapsedSec, 0.95f);
                float swirl2 = Mth.cos(elapsedSec * Mth.TWO_PI * 0.95f);
                float squeeze = MotionCurves.easeOutCubic(c);
                out.torsoPitch = (5.0f + 4.0f * squeeze) * D2R;
                out.torsoYaw = (swirl * 8.0f * (1.0f - 0.5f * squeeze)) * D2R;

                out.rightArmX = (-72.0f + swirl * 10.0f + tremor * 1.6f) * D2R;
                out.rightArmY = (-12.0f - 18.0f * squeeze + swirl2 * 10.0f) * D2R;
                out.rightArmZ = (28.0f - 14.0f * squeeze) * D2R;
                out.rightElbowBend = (58.0f + 18.0f * squeeze + swirl * 8.0f) * D2R;
                out.rightForearmTwist = (16.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-72.0f - swirl * 10.0f + tremor * 1.6f) * D2R;
                out.leftArmY = (12.0f + 18.0f * squeeze - swirl2 * 10.0f) * D2R;
                out.leftArmZ = (-28.0f + 14.0f * squeeze) * D2R;
                out.leftElbowBend = (58.0f + 18.0f * squeeze - swirl * 8.0f) * D2R;
                out.leftForearmTwist = (-16.0f) * D2R;
                out.leftArmWeight = 1.0f;
            }
            case AERO_DOME_HOLD -> {

                float k = MotionCurves.kineticBurst(u, 0.14f, 0.42f, 0.72f, 0.18f, 0.10f);
                float posK = Math.max(0.0f, k);
                out.torsoPitch = (-6.0f * k) * D2R;
                out.rightArmX = (-96.0f * k) * D2R;
                out.rightArmZ = (46.0f * posK) * D2R;
                out.rightElbowBend = (44.0f - 16.0f * posK) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-96.0f * k) * D2R;
                out.leftArmZ = (-46.0f * posK) * D2R;
                out.leftElbowBend = (44.0f - 16.0f * posK) * D2R;
                out.leftArmWeight = 1.0f;
            }

            case MENTAL_REMOTE_CLICK -> {

                float lift = MotionCurves.easeOutCubic(Math.clamp(u / 0.24f, 0.0f, 1.0f));
                float press = Mth.sin(Math.clamp((u - 0.24f) / 0.22f, 0.0f, 1.0f) * Mth.PI);
                float fade = 1.0f - MotionCurves.easeInOutCubic(Math.clamp((u - 0.68f) / 0.32f, 0.0f, 1.0f));
                float env = lift * fade;

                out.torsoPitch = (-2.5f * env) * D2R;
                out.torsoYaw = (10.0f * env) * D2R;
                out.torsoRoll = (2.5f * env) * D2R;
                out.headLookStabilize = 0.90f;

                out.rightArmX = (-76.0f - 8.0f * press) * env * D2R;
                out.rightArmY = (-12.0f) * env * D2R;
                out.rightArmZ = (10.0f + 4.0f * press) * env * D2R;
                out.rightElbowBend = (34.0f - 8.0f * press) * env * D2R;
                out.rightForearmTwist = (-14.0f) * env * D2R;
                out.rightArmWeight = env;

                out.leftArmX = (-16.0f) * env * D2R;
                out.leftArmY = (-12.0f) * env * D2R;
                out.leftArmZ = (-14.0f) * env * D2R;
                out.leftElbowBend = (34.0f) * env * D2R;
                out.leftArmWeight = 0.65f * env;
            }
            case MENTAL_TEMPLE_FOCUS -> {

                out.torsoPitch = (-3.0f + breath * 1.2f) * D2R;
                out.torsoYaw = (8.0f) * D2R;
                out.headRollAdd = (5.0f + breath) * D2R;
                out.headLookStabilize = 0.85f;

                out.rightArmX = (-14.0f + breath * 1.5f) * D2R;
                out.rightArmY = (44.0f) * D2R;
                out.rightArmZ = (96.0f + breath * 1.5f) * D2R;
                out.rightElbowBend = (108.0f) * D2R;
                out.rightForearmTwist = (24.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-18.0f + breath * 2.0f) * D2R;
                out.leftArmY = (-10.0f) * D2R;
                out.leftArmZ = (-14.0f) * D2R;
                out.leftElbowBend = (36.0f) * D2R;
                out.leftArmWeight = 0.72f;
            }
            case MENTAL_QUEEN_SHATTER -> {

                float raise = MotionCurves.smoothStep(Math.clamp(u / 0.28f, 0.0f, 1.0f));
                float snap = MotionCurves.easeOutExpo(Math.clamp((u - 0.30f) / 0.22f, 0.0f, 1.0f));
                float fade = 1.0f - MotionCurves.easeInOutCubic(Math.clamp((u - 0.72f) / 0.28f, 0.0f, 1.0f));
                float env = raise * fade;

                out.torsoPitch = Mth.lerp(snap, -10.0f, 10.0f) * env * D2R;
                out.torsoYaw = Mth.lerp(snap, 16.0f, -16.0f) * env * D2R;

                out.rightArmX = Mth.lerp(snap, -142.0f, -54.0f) * env * D2R;
                out.rightArmY = Mth.lerp(snap, 14.0f, -20.0f) * env * D2R;
                out.rightArmZ = Mth.lerp(snap, 30.0f, 14.0f) * env * D2R;
                out.rightElbowBend = Mth.lerp(snap, 34.0f, 18.0f) * env * D2R;
                out.rightArmWeight = env;

                out.leftArmX = Mth.lerp(snap, -24.0f, 16.0f) * env * D2R;
                out.leftArmZ = (-24.0f * snap - 12.0f) * env * D2R;
                out.leftElbowBend = Mth.lerp(snap, 42.0f, 28.0f) * env * D2R;
                out.leftArmWeight = 0.80f * env;

                out.leftLegX = (-18.0f * snap) * env * D2R;
                out.leftKneeBend = (28.0f * snap) * env * D2R;
                out.rightLegX = (16.0f * snap) * env * D2R;
                out.rightKneeBend = (22.0f * snap) * env * D2R;
                out.legWeight = 0.72f * env;
            }

            case MATTER_WEAVE -> {

                float alt = MotionCurves.breathWave(elapsedSec, 0.75f);
                out.torsoPitch = (-4.5f + breath * 1.4f) * D2R;

                out.rightArmX = (-74.0f + alt * 8.0f) * D2R;
                out.rightArmY = (-16.0f + breath * 5.0f) * D2R;
                out.rightArmZ = (28.0f + alt * 5.0f) * D2R;
                out.rightElbowBend = (58.0f - alt * 10.0f) * D2R;
                out.rightForearmTwist = (-18.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = (-74.0f - alt * 8.0f) * D2R;
                out.leftArmY = (16.0f - breath * 5.0f) * D2R;
                out.leftArmZ = (-28.0f + alt * 5.0f) * D2R;
                out.leftElbowBend = (58.0f + alt * 10.0f) * D2R;
                out.leftForearmTwist = (18.0f) * D2R;
                out.leftArmWeight = 1.0f;
            }
            case SLASH_SWEEP ->
                    evaluatePlaneSyncedSlash(rollRadians, forwardX, forwardY, forwardZ, u, false, true, leftHanded, out);
            case WINGS_SPREAD -> {

                float k = MotionCurves.kineticBurst(u, 0.18f, 0.44f, 0.76f, 0.25f, 0.14f);
                float phase = Math.clamp((k + 0.25f) / 1.39f, 0.0f, 1.0f);
                float posK = Math.max(0.0f, k);
                out.pelvisY = Mth.lerp(phase, 1.2f, -0.6f);
                out.torsoPitch = (-16.0f * k) * D2R;
                out.headPitchAdd = (-12.0f * posK) * D2R;

                out.rightArmX = Mth.lerp(phase, -54.0f, -86.0f) * D2R;
                out.rightArmY = Mth.lerp(phase, -30.0f, 22.0f) * D2R;
                out.rightArmZ = Mth.lerp(phase, 10.0f, 62.0f) * D2R;
                out.rightElbowBend = Mth.lerp(phase, 84.0f, 22.0f) * D2R;
                out.rightArmWeight = 1.0f;

                out.leftArmX = Mth.lerp(phase, -54.0f, -86.0f) * D2R;
                out.leftArmY = Mth.lerp(phase, 30.0f, -22.0f) * D2R;
                out.leftArmZ = Mth.lerp(phase, -10.0f, -62.0f) * D2R;
                out.leftElbowBend = Mth.lerp(phase, 84.0f, 22.0f) * D2R;
                out.leftArmWeight = 1.0f;

                out.rightKneeBend = Mth.lerp(phase, 30.0f, 22.0f) * D2R;
                out.leftKneeBend = Mth.lerp(phase, 30.0f, 22.0f) * D2R;
                out.legWeight = 0.60f;
            }
            default -> {
            }
        }
    }

    public static Vector2f resolveSlashSweep2D(
            float forwardX,
            float forwardY,
            float forwardZ,
            float rollRadians,
            Vector2f out
    ) {
        Vector3f fwd = new Vector3f(forwardX, forwardY, forwardZ);
        if (!Float.isFinite(fwd.x) || !Float.isFinite(fwd.y) || !Float.isFinite(fwd.z)
                || fwd.lengthSquared() < 1.0e-6f) {
            fwd.set(0.0f, 0.0f, 1.0f);
        } else {
            fwd.normalize();
        }
        float theta = Float.isFinite(rollRadians) ? rollRadians : 0.0f;
        Quaternionf qFan = new Quaternionf().rotationTo(0.0f, 0.0f, 1.0f, fwd.x, fwd.y, fwd.z);
        if (theta != 0.0f) {
            qFan.rotateZ(theta);
        }

        Vector3f worldSweep = qFan.transform(new Vector3f(1.0f, 0.0f, 0.0f));

        Vector3f right = new Vector3f(fwd).cross(0.0f, 1.0f, 0.0f);
        if (right.lengthSquared() < 1.0e-5f) {
            right.set(1.0f, 0.0f, 0.0f);
        } else {
            right.normalize();
        }
        Vector3f up = new Vector3f(right).cross(fwd).normalize();

        float sr = worldSweep.dot(right);
        float su = worldSweep.dot(up);
        float len = (float) Math.hypot(sr, su);
        if (len < 1.0e-5f) {
            return out.set(-1.0f, 0.0f);
        }
        return out.set(sr / len, su / len);
    }

    public static float monotonicSlashPhase(float u, boolean heavy) {
        float windEnd = heavy ? 0.16f : 0.12f;
        float strikeEnd = heavy ? 0.74f : 0.70f;
        if (u <= windEnd) {
            return 0.0f;
        }
        if (u >= strikeEnd) {
            return 1.0f;
        }
        float t = (u - windEnd) / (strikeEnd - windEnd);
        return MotionCurves.easeOutCubic(t);
    }

    public static boolean usesWorldProjectedSlashPlane(SkillCastPoseId pose) {
        return pose == SkillCastPoseId.SLASH_SWEEP
                || pose == SkillCastPoseId.MELT_ZERO_POINT_CUT;
    }

    private static void evaluatePlaneSyncedSlash(
            float rollRadians,
            float forwardX,
            float forwardY,
            float forwardZ,
            float u,
            boolean heavy,
            boolean strictlySingleHand,
            boolean leftHanded,
            KinematicPlayerRig.PoseTarget out
    ) {
        float phase = monotonicSlashPhase(u, heavy);
        float midPeak = Mth.sin(phase * Mth.PI);

        Vector2f sweep = resolveSlashSweep2D(forwardX, forwardY, forwardZ, rollRadians, new Vector2f());
        float travel = 2.0f * phase - 1.0f;
        float hx = sweep.x * travel;
        float hy = sweep.y * travel;

        out.pelvisY = (heavy ? 1.2f : 0.85f) * midPeak;
        out.torsoPitch = (4.0f - hy * (heavy ? 13.0f : 10.0f) + midPeak * 6.0f) * D2R;
        out.torsoYaw = (hx * (heavy ? 28.0f : 24.0f)) * D2R;
        out.torsoRoll = (sweep.y * 9.0f * midPeak) * D2R;

        float armX = (-84.0f - hy * (heavy ? 52.0f : 46.0f)) * D2R;

        float armY = (hx * 42.0f + (leftHanded ? 6.0f : -6.0f)) * D2R;

        float sideSign = leftHanded ? -1.0f : 1.0f;
        float outerCoord = sideSign * hx;
        float armZ = sideSign * (20.0f + outerCoord * 20.0f + Math.max(0.0f, hy) * 14.0f) * D2R;

        float elbowBend = (52.0f - 38.0f * midPeak) * D2R;
        float forearmTwist = (sweep.y * 38.0f * sideSign) * D2R;

        if (!leftHanded) {
            out.rightArmX = armX;
            out.rightArmY = armY;
            out.rightArmZ = armZ;
            out.rightElbowBend = elbowBend;
            out.rightForearmTwist = forearmTwist;
            out.rightArmWeight = 1.0f;
            if (strictlySingleHand) {
                out.leftArmWeight = 0.0f;
            } else {
                out.leftArmX = Mth.lerp(phase, -22.0f, 24.0f) * D2R;
                out.leftArmZ = (-20.0f) * D2R;
                out.leftElbowBend = (36.0f) * D2R;
                out.leftArmWeight = 0.72f;
            }
        } else {
            out.leftArmX = armX;
            out.leftArmY = armY;
            out.leftArmZ = armZ;
            out.leftElbowBend = elbowBend;
            out.leftForearmTwist = forearmTwist;
            out.leftArmWeight = 1.0f;
            if (strictlySingleHand) {
                out.rightArmWeight = 0.0f;
            } else {
                out.rightArmX = Mth.lerp(phase, -22.0f, 24.0f) * D2R;
                out.rightArmZ = (20.0f) * D2R;
                out.rightElbowBend = (36.0f) * D2R;
                out.rightArmWeight = 0.72f;
            }
        }

        out.leftLegX = (-20.0f * midPeak) * D2R;
        out.leftKneeBend = (28.0f * midPeak) * D2R;
        out.rightLegX = (18.0f * midPeak) * D2R;
        out.rightKneeBend = (22.0f * midPeak) * D2R;
        out.legWeight = (heavy ? 0.85f : 0.72f);
    }

    public static void triggerCameraImpulse(SkillCastPoseId pose, float rollRadians, boolean mirrored) {
        float strength = pose.cameraImpulseStrength();
        if (strength <= 0.01f) return;
        float mirrorSign = mirrored ? -1.0f : 1.0f;
        switch (pose) {
            case ELECTRO_RAILGUN_FIRE -> SkillCastCameraImpulse.addImpulse(-34.0f, 6.0f * mirrorSign, strength);
            case VECTOR_GROUND_STOMP -> SkillCastCameraImpulse.addImpulse(32.0f, 0.0f, strength);
            case MELT_ZERO_POINT_CUT, SLASH_SWEEP -> {
                float theta = Float.isFinite(rollRadians) ? rollRadians : 0.0f;

                float sweepYaw = -Mth.cos(theta) * 20.0f * mirrorSign;
                float sweepPitch = -Mth.sin(theta) * 14.0f;
                SkillCastCameraImpulse.addImpulse(sweepPitch, sweepYaw, strength);
            }
            case MELT_PALM_BEAM, VECTOR_ABYSS_SEVER ->
                    SkillCastCameraImpulse.addImpulse(-22.0f, 10.0f * mirrorSign, strength);
            case TELEPORT_SNAP_BLINK, MELT_JET_DASH ->
                    SkillCastCameraImpulse.addImpulse(12.0f, 20.0f * mirrorSign, strength);
            case VECTOR_WING_SURGE, ELECTRO_NOVA_BURST -> SkillCastCameraImpulse.addImpulse(-18.0f, 0.0f, strength);
            case ELECTRO_SKY_CALL, MENTAL_QUEEN_SHATTER ->
                    SkillCastCameraImpulse.addImpulse(20.0f, 4.0f * mirrorSign, strength);
            default -> SkillCastCameraImpulse.addImpulse(-12.0f, 8.0f * mirrorSign, strength);
        }
    }
}
