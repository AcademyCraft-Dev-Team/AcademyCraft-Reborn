package org.academy.internal.client.animation;

import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointBendFieldTest {
    @Test
    void zeroBendIsExactIdentityAcrossAllModes() {
        JointBendField[] fields = {
                JointBendField.arm(0.0f, 0.0f),
                JointBendField.leg(0.0f),
                JointBendField.spine(0.0f, 0.0f, 0.0f)
        };
        Vector3f p = new Vector3f();
        Vector3f n = new Vector3f();
        for (JointBendField field : fields) {
            assertFalse(field.isActive());
            for (float y : new float[]{-2.0f, 0.0f, 4.0f, 6.0f, 10.0f, 12.0f}) {
                field.deformPoint(-2.0f, y, 1.5f, -1.0f, 0.0f, p);
                assertEquals(-2.0f, p.x, 1.0e-5f);
                assertEquals(y, p.y, 1.0e-5f);
                assertEquals(1.5f, p.z, 1.0e-5f);

                field.deformNormal(0.0f, 0.0f, -1.0f, y, n);
                assertEquals(0.0f, n.x, 1.0e-5f);
                assertEquals(0.0f, n.y, 1.0e-5f);
                assertEquals(-1.0f, n.z, 1.0e-5f);
            }
        }
    }

    @Test
    void deep125DegElbowAnd115DegKneeNeverFoldOrInvertEvenOnThickArmorShells() {
        // Test both base skin (half-thickness 2.0 px) AND +1.0 px inflated diamond armor (half-thickness 3.0 px)!
        JointBendField maxElbow = JointBendField.arm(JointBendField.MAX_ELBOW_BEND_RAD, 0.0f);
        JointBendField maxKnee = JointBendField.leg(JointBendField.MAX_KNEE_BEND_RAD);

        float[] radii = {2.0f, 2.25f, 2.5f, 3.0f};
        for (float r : radii) {
            // Inner crease of ARM is front face z = -r (normal 0,0,-1); vertical span [-2, 10]
            verifyNonInvertingInnerFace(maxElbow, -2.0f, 10.0f, -r, new Vector3f(0.0f, 0.0f, -1.0f),
                    "ARM max 125 deg r=" + r);
            // Inner crease of LEG is back face z = +r (normal 0,0,+1); vertical span [0, 12]
            verifyNonInvertingInnerFace(maxKnee, 0.0f, 12.0f, r, new Vector3f(0.0f, 0.0f, 1.0f),
                    "LEG max 115 deg r=" + r);
        }
    }

    private static void verifyNonInvertingInnerFace(
            JointBendField field, float minY, float maxY, float faceZ, Vector3f origNormal, String label
    ) {
        float[] rings = ArticulatedLimbDeformer.RING_T;
        Vector3f p0 = new Vector3f(), p1 = new Vector3f(), p2 = new Vector3f(), p3 = new Vector3f();
        Vector3f refNorm = new Vector3f();
        for (int i = 0; i < rings.length - 1; i++) {
            float y0 = Mth.lerp(rings[i], minY, maxY);
            float y1 = Mth.lerp(rings[i + 1], minY, maxY);
            // Quad ordered (left-top, right-top, right-bot, left-bot) on the face
            float xA = origNormal.z < 0 ? -2.0f : 2.0f;
            float xB = -xA;
            field.deformPoint(xA, y0, faceZ, 0.0f, 0.0f, p0);
            field.deformPoint(xB, y0, faceZ, 0.0f, 0.0f, p1);
            field.deformPoint(xB, y1, faceZ, 0.0f, 0.0f, p2);
            field.deformPoint(xA, y1, faceZ, 0.0f, 0.0f, p3);

            // Cross product of actual deformed top-to-bottom edge and horizontal edge must point WITH deformed outward normal!
            Vector3f horiz = new Vector3f(p1).sub(p0);
            Vector3f vert = new Vector3f(p3).sub(p0);
            Vector3f cross = new Vector3f(horiz).cross(vert); // for front face (-Z): (+X) x (+Y) = +Z -> wait: flip sign
            // Reference undeformed cross: (xB - xA, 0, 0) x (0, y1 - y0, 0) = (0, 0, (xB - xA)*(y1 - y0))
            // For faceZ < 0 (origNorm = -Z): xA=-2, xB=+2 => xB-xA = +4 => horiz x vert = +Z, so vert x horiz = -Z!
            // For faceZ > 0 (origNorm = +Z): xA=+2, xB=-2 => xB-xA = -4 => horiz x vert = -Z, so vert x horiz = +Z!
            Vector3f outwardAreaVec = new Vector3f(vert).cross(horiz);
            float midY = 0.5f * (y0 + y1);
            field.deformNormal(origNormal.x, origNormal.y, origNormal.z, midY, refNorm);
            float signedArea = outwardAreaVec.dot(refNorm);
            assertTrue(signedArea > 0.05f,
                    "Inner mesh folded/inverted on " + label + " strip " + i + " (y=" + y0 + ".." + y1
                            + "): signedArea=" + signedArea);
        }
    }

    @Test
    void elbowTwistWristDeltaMatchesFullVanillaItemInHandLayerChain() {
        JointBendField clamped = JointBendField.arm(-45.0f * Mth.DEG_TO_RAD, 0.0f);
        assertFalse(clamped.isActive());

        // 85 deg bend + 42 deg forearm twist on right arm (post-translateToHand twist pivot X = -1.0 px!)
        JointBendField bent = JointBendField.arm(85.0f * Mth.DEG_TO_RAD, 42.0f * Mth.DEG_TO_RAD);
        float twistPivotX = -1.0f;
        Matrix4f wristDelta = bent.computeWristDeltaMatrix(JointBendField.ARM_MAX_Y, twistPivotX);

        // Simulate vanilla ItemInHandLayer.submitArmWithItem chain after translateToHand for RIGHT arm:
        // Rx(-90 deg) * Ry(180 deg) * translate(+1/16, 2/16, -10/16) -> maps to arm-local (-1, 10, -2) px!
        Matrix4f vanillaGripChain = new Matrix4f(wristDelta)
                .rotateX(-Mth.HALF_PI)
                .rotateY(Mth.PI)
                .translate(1.0f / 16.0f, 2.0f / 16.0f, -10.0f / 16.0f);
        Vector3f actualGripBlocks = vanillaGripChain.transformPosition(new Vector3f(0.0f, 0.0f, 0.0f));

        // Expected deformed palm grip at (-1.0, 10.0, -2.0) around arm cube center (-1.0, 0.0)!
        Vector3f expectedGripPx = bent.deformPoint(-1.0f, 10.0f, -2.0f, -1.0f, 0.0f, new Vector3f());
        assertEquals(expectedGripPx.x / 16.0f, actualGripBlocks.x, 1.0e-3f);
        assertEquals(expectedGripPx.y / 16.0f, actualGripBlocks.y, 1.0e-3f);
        assertEquals(expectedGripPx.z / 16.0f, actualGripBlocks.z, 1.0e-3f);
    }

    @Test
    void kneeBendsBackwardOnlyAndRenderedLegDropMatchesDeformedSole() {
        JointBendField hyper = JointBendField.leg(-30.0f * Mth.DEG_TO_RAD);
        assertFalse(hyper.isActive());

        JointBendField bent90 = JointBendField.leg(90.0f * Mth.DEG_TO_RAD);
        assertTrue(bent90.isActive());
        Vector3f sole = bent90.deformPoint(0.0f, 12.0f, 0.0f, 0.0f, 0.0f, new Vector3f());
        assertTrue(sole.z > 4.5f, "Shin should curve backward (+Z), got z=" + sole.z);

        float straightDrop = JointBendField.computeRenderedLegVerticalDrop(0.0f, 0.0f, 0.0f, JointBendField.leg(0.0f));
        float bentDrop = JointBendField.computeRenderedLegVerticalDrop(0.0f, 0.0f, 0.0f, bent90);
        assertEquals(12.0f, straightDrop, 1.0e-4f);
        assertEquals(sole.y, bentDrop, 1.0e-4f);
        assertTrue(bentDrop < straightDrop);
    }

    @Test
    void spineLocksPelvisBottomWhileCurvingSmoothlyToUpperChest() {
        JointBendField spine = JointBendField.spine(
                24.0f * Mth.DEG_TO_RAD,
                -28.0f * Mth.DEG_TO_RAD,
                10.0f * Mth.DEG_TO_RAD
        );
        assertTrue(spine.isActive());

        for (float y : new float[]{9.5f, 10.5f, 12.0f}) {
            Vector3f p = spine.deformPoint(3.0f, y, -2.0f, 0.0f, 0.0f, new Vector3f());
            assertEquals(3.0f, p.x, 1.0e-5f);
            assertEquals(y, p.y, 1.0e-5f);
            assertEquals(-2.0f, p.z, 1.0e-5f);
        }

        Vector3f neckPos = new Vector3f();
        Quaternionf neckRot = new Quaternionf();
        spine.evaluateSpineAttachment(0.0f, 0.0f, 0.0f, neckPos, neckRot);
        assertTrue(neckPos.z < -1.5f);
    }

    @Test
    void renderScopeBlocksBendOutsideHumanoidModelPass() {
        assertFalse(ArticulatedRenderScope.isInHumanoidPass());
        assertNull(ArticulatedRenderScope.current());
        ArticulatedRenderScope.beginHumanoidPass();
        try {
            assertTrue(ArticulatedRenderScope.isInHumanoidPass());
        } finally {
            ArticulatedRenderScope.endHumanoidPass();
        }
        assertFalse(ArticulatedRenderScope.isInHumanoidPass());
        assertNull(ArticulatedRenderScope.current());
    }
}
