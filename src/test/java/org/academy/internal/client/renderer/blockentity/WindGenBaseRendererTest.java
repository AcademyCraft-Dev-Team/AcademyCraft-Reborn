package org.academy.internal.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.Direction;
import org.academy.internal.client.model.WindGenBaseModel;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WindGenBaseRendererTest {
    @Test
    void screenPivotFacesTheInteractionSideInEveryOrientation() {
        var base = WindGenBaseModel.MODEL.root().getChild("all");
        var screen = base.getChild("screen");
        for (var facing : Direction.Plane.HORIZONTAL) {
            var poses = new PoseStack();
            WindGenBaseRenderer.positionBase(poses, facing);
            base.translateAndRotate(poses);
            screen.translateAndRotate(poses);
            var pivot = poses.last().pose().transformPosition(new Vector3f());
            assertEquals(0.5f + 0.625f * facing.getStepX(), pivot.x, 1e-5f, facing.toString());
            assertEquals(0.5f + 0.625f * facing.getStepZ(), pivot.z, 1e-5f, facing.toString());
        }
    }
}
