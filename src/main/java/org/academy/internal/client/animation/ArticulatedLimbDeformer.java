package org.academy.internal.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.academy.internal.client.render.entitycut.CutVertexCapture;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.List;

/**
 * Multi-ring curved-joint mesh compiler operating directly on vanilla {@link ModelPart.Cube}s.
 *
 * <p>Subdivides the 4 vertical faces of each cuboid into 8 seamless horizontal rings (heavily
 * concentrated across the elbow/knee/waist bend band), derives outward geometric normals directly
 * from the deformed quad surface (aligned with the deformed face orientation so lighting and
 * culling remain strictly valid under deep flexion), and preserves exact vanilla UVs, Steve/Alex
 * dimensions, outer skin overlays, and all armor layers.</p>
 */
public final class ArticulatedLimbDeformer {
    /** 8 segments (9 rings) with denser sampling across the curved joint middle band. */
    public static final float[] RING_T = {
            0.0f, 0.16f, 0.28f, 0.39f, 0.50f, 0.61f, 0.72f, 0.84f, 1.0f
    };

    private static final float INV_16 = 1.0f / 16.0f;

    private ArticulatedLimbDeformer() {
    }

    /** Compiles all cubes of a ModelPart using the given active {@link JointBendField}. */
    public static void compileDeformed(
            List<ModelPart.Cube> cubes,
            JointBendField field,
            PoseStack.Pose pose,
            VertexConsumer consumer,
            int packedLight,
            int packedOverlay,
            int color
    ) {
        if (cubes.isEmpty()) return;
        Matrix4f poseMat = pose.pose();
        Vector3f p0 = new Vector3f();
        Vector3f p1 = new Vector3f();
        Vector3f p2 = new Vector3f();
        Vector3f p3 = new Vector3f();
        Vector3f geoNorm = new Vector3f();
        Vector3f refNorm = new Vector3f();
        Vector3f worldPos = new Vector3f();
        Vector3f worldNorm = new Vector3f();

        for (ModelPart.Cube cube : cubes) {
            CutVertexCapture.beginComponent(consumer);

            float centerX = 0.5f * (cube.minX + cube.maxX);
            float centerZ = 0.5f * (cube.minZ + cube.maxZ);
            float spanY = cube.maxY - cube.minY;
            boolean canSubdivide = spanY >= 3.0f;

            for (ModelPart.Polygon polygon : cube.polygons) {
                ModelPart.Vertex[] verts = polygon.vertices();
                if (verts.length != 4) continue;
                Vector3fc polyNorm = polygon.normal();

                if (!canSubdivide || Math.abs(polyNorm.y()) > 0.5f) {
                    emitSingleQuad(verts, polyNorm, centerX, centerZ, field, pose, poseMat,
                            consumer, packedLight, packedOverlay, color, p0, refNorm, worldPos, worldNorm);
                } else {
                    emitSubdividedVerticalFace(verts, polyNorm, centerX, centerZ, field, pose, poseMat,
                            consumer, packedLight, packedOverlay, color,
                            p0, p1, p2, p3, geoNorm, refNorm, worldPos, worldNorm);
                }
            }
        }
    }

    private static void emitSingleQuad(
            ModelPart.Vertex[] verts,
            Vector3fc polyNorm,
            float centerX,
            float centerZ,
            JointBendField field,
            PoseStack.Pose pose,
            Matrix4f poseMat,
            VertexConsumer consumer,
            int packedLight,
            int packedOverlay,
            int color,
            Vector3f tmpPos,
            Vector3f tmpNorm,
            Vector3f worldPos,
            Vector3f worldNorm
    ) {
        for (int i = 0; i < 4; i++) {
            ModelPart.Vertex v = verts[i];
            field.deformPoint(v.x(), v.y(), v.z(), centerX, centerZ, tmpPos);
            field.deformNormal(polyNorm.x(), polyNorm.y(), polyNorm.z(), v.y(), tmpNorm);
            poseMat.transformPosition(tmpPos.x * INV_16, tmpPos.y * INV_16, tmpPos.z * INV_16, worldPos);
            pose.transformNormal(tmpNorm.x, tmpNorm.y, tmpNorm.z, worldNorm);
            consumer.addVertex(
                    worldPos.x, worldPos.y, worldPos.z,
                    color,
                    v.u(), v.v(),
                    packedOverlay, packedLight,
                    worldNorm.x, worldNorm.y, worldNorm.z
            );
        }
    }

    /**
     * Subdivides a 4-vertex vertical face into {@code RING_T.length - 1} horizontal quad strips,
     * deriving each strip's surface normal directly from the deformed quad edges (fallback to deformed
     * reference normal if degenerate) so lighting stays physically smooth under any bend angle.
     */
    private static void emitSubdividedVerticalFace(
            ModelPart.Vertex[] verts,
            Vector3fc polyNorm,
            float centerX,
            float centerZ,
            JointBendField field,
            PoseStack.Pose pose,
            Matrix4f poseMat,
            VertexConsumer consumer,
            int packedLight,
            int packedOverlay,
            int color,
            Vector3f p0,
            Vector3f p1,
            Vector3f p2,
            Vector3f p3,
            Vector3f geoNorm,
            Vector3f refNorm,
            Vector3f worldPos,
            Vector3f worldNorm
    ) {
        boolean edge01Horizontal = Math.abs(verts[0].y() - verts[1].y()) <= Math.abs(verts[0].y() - verts[3].y());
        ModelPart.Vertex a0, b0, a1, b1;
        boolean swapWinding;
        if (edge01Horizontal) {
            a0 = verts[0];
            b0 = verts[1];
            b1 = verts[2];
            a1 = verts[3];
            swapWinding = false;
        } else {
            a0 = verts[0];
            b0 = verts[3];
            b1 = verts[2];
            a1 = verts[1];
            swapWinding = true;
        }

        int rings = RING_T.length;
        for (int r = 0; r < rings - 1; r++) {
            float t0 = RING_T[r];
            float t1 = RING_T[r + 1];

            // Compute the 4 deformed strip corners in exact cyclic order matching original polygon winding.
            float u0, v0, u1, v1, u2, v2, u3, v3;
            float midY;
            if (!swapWinding) {
                deformLerp(a0, a1, t0, centerX, centerZ, field, p0);
                u0 = lerp(a0.u(), a1.u(), t0); v0 = lerp(a0.v(), a1.v(), t0);

                deformLerp(b0, b1, t0, centerX, centerZ, field, p1);
                u1 = lerp(b0.u(), b1.u(), t0); v1 = lerp(b0.v(), b1.v(), t0);

                deformLerp(b0, b1, t1, centerX, centerZ, field, p2);
                u2 = lerp(b0.u(), b1.u(), t1); v2 = lerp(b0.v(), b1.v(), t1);

                deformLerp(a0, a1, t1, centerX, centerZ, field, p3);
                u3 = lerp(a0.u(), a1.u(), t1); v3 = lerp(a0.v(), a1.v(), t1);
            } else {
                deformLerp(a0, a1, t0, centerX, centerZ, field, p0);
                u0 = lerp(a0.u(), a1.u(), t0); v0 = lerp(a0.v(), a1.v(), t0);

                deformLerp(a0, a1, t1, centerX, centerZ, field, p1);
                u1 = lerp(a0.u(), a1.u(), t1); v1 = lerp(a0.v(), a1.v(), t1);

                deformLerp(b0, b1, t1, centerX, centerZ, field, p2);
                u2 = lerp(b0.u(), b1.u(), t1); v2 = lerp(b0.v(), b1.v(), t1);

                deformLerp(b0, b1, t0, centerX, centerZ, field, p3);
                u3 = lerp(b0.u(), b1.u(), t0); v3 = lerp(b0.v(), b1.v(), t0);
            }
            midY = lerp(a0.y(), a1.y(), 0.5f * (t0 + t1));

            // Derive true geometric normal from deformed diagonals (p2 - p0) x (p3 - p1), oriented with deformed refNormal!
            field.deformNormal(polyNorm.x(), polyNorm.y(), polyNorm.z(), midY, refNorm);
            computeAlignedQuadNormal(p0, p1, p2, p3, refNorm, geoNorm);
            pose.transformNormal(geoNorm.x, geoNorm.y, geoNorm.z, worldNorm);

            emitDeformedCorner(p0, u0, v0, poseMat, consumer, packedLight, packedOverlay, color, worldPos, worldNorm);
            emitDeformedCorner(p1, u1, v1, poseMat, consumer, packedLight, packedOverlay, color, worldPos, worldNorm);
            emitDeformedCorner(p2, u2, v2, poseMat, consumer, packedLight, packedOverlay, color, worldPos, worldNorm);
            emitDeformedCorner(p3, u3, v3, poseMat, consumer, packedLight, packedOverlay, color, worldPos, worldNorm);
        }
    }

    /**
     * Pure geometric normal helper exposed for deterministic unit tests verifying zero inner-mesh folding.
     * Computes {@code ((p2 - p0) x (p3 - p1))} and aligns its sign with {@code refNorm}.
     */
    public static void computeAlignedQuadNormal(
            Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3,
            Vector3f refNorm, Vector3f out
    ) {
        float ax = p2.x - p0.x, ay = p2.y - p0.y, az = p2.z - p0.z;
        float bx = p3.x - p1.x, by = p3.y - p1.y, bz = p3.z - p1.z;
        out.set(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx);
        float lenSq = out.lengthSquared();
        if (lenSq < 1.0e-8f) {
            out.set(refNorm);
            return;
        }
        out.mul((float) (1.0 / Math.sqrt(lenSq)));
        if (out.dot(refNorm) < 0.0f) {
            out.negate();
        }
    }

    private static void deformLerp(
            ModelPart.Vertex start, ModelPart.Vertex end, float t,
            float centerX, float centerZ, JointBendField field, Vector3f out
    ) {
        float x = lerp(start.x(), end.x(), t);
        float y = lerp(start.y(), end.y(), t);
        float z = lerp(start.z(), end.z(), t);
        field.deformPoint(x, y, z, centerX, centerZ, out);
    }

    private static void emitDeformedCorner(
            Vector3f localPx,
            float u,
            float v,
            Matrix4f poseMat,
            VertexConsumer consumer,
            int packedLight,
            int packedOverlay,
            int color,
            Vector3f worldPos,
            Vector3f worldNorm
    ) {
        poseMat.transformPosition(localPx.x * INV_16, localPx.y * INV_16, localPx.z * INV_16, worldPos);
        consumer.addVertex(
                worldPos.x, worldPos.y, worldPos.z,
                color,
                u, v,
                packedOverlay, packedLight,
                worldNorm.x, worldNorm.y, worldNorm.z
        );
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
