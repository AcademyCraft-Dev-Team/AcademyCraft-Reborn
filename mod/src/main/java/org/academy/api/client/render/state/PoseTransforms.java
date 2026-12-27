package org.academy.api.client.render.state;

import com.mojang.blaze3d.vertex.PoseStack;

public final class PoseTransforms {
    private PoseTransforms() {}

    public static void copy(PoseStack.Pose target, PoseStack.Pose source) {
        target.pose().set(source.pose());
        target.normal().set(source.normal());
    }
}
