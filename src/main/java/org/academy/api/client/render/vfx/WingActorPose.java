package org.academy.api.client.render.vfx;

import org.academy.internal.client.render.vfx.WingAvatarRegistry;
import org.joml.Matrix4fc;

/** Supplies an animated torso in camera-relative model space to the native wing effects. */
public final class WingActorPose {
    private WingActorPose() {}

    public static void submit(int entityId, Matrix4fc torso) {
        WingAvatarRegistry.captureTorso(entityId, torso);
    }
}
