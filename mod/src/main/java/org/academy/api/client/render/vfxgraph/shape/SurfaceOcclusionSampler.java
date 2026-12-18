package org.academy.api.client.render.vfxgraph.shape;

import org.joml.Vector3fc;
import org.joml.Vector4f;

@FunctionalInterface
public interface SurfaceOcclusionSampler {
    boolean sample(int group, Vector3fc localRoot, Vector3fc localTip, Vector3fc surfaceNormal,
                   float halfWidth, Vector4f allowedPlane);

    default boolean sampleFan(int group, Vector3fc localRoot, Vector3fc centerTip,
                              Vector3fc edgeTipA, Vector3fc edgeTipB, Vector3fc surfaceNormal,
                              float halfWidth, Vector4f allowedPlane) {
        return sample(group, localRoot, centerTip, surfaceNormal, halfWidth, allowedPlane);
    }
}
