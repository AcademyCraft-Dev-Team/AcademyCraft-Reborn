package org.academy.internal.client.animation;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import org.academy.api.client.render.state.AvatarRenderState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EntityRenderContextTest {
    @Test
    void fixedMouseLookSurvivesTheWorldTickBoundary() {
        var state = new AvatarRenderState();
        state.isPassenger = true;
        for (var phase : new float[]{0.0F, 0.25F, 0.75F, 0.99F, 0.0F}) {
            state.bodyRot = Mth.rotLerp(phase, 42.0F, 195.0F);
            state.yRot = Mth.wrapDegrees(210.0F - state.bodyRot);
            state.xRot = Mth.lerp(phase, 65.0F, -10.0F);
            state.outlineColor = -1;

            EntityRenderContext.applyInventoryPose(state, 195.0F, 210.0F, -10.0F);

            assertEquals(195.0F, state.bodyRot);
            assertEquals(15.0F, state.yRot);
            assertEquals(-10.0F, state.xRot);
            assertEquals(0, state.outlineColor);
        }
    }

    @Test
    void glidingPreviewKeepsTheHeadLevelAndWrapsRelativeYaw() {
        var state = new AvatarRenderState();
        state.pose = Pose.FALL_FLYING;

        EntityRenderContext.applyInventoryPose(state, 170.0F, -175.0F, 24.0F);

        assertEquals(170.0F, state.bodyRot);
        assertEquals(15.0F, state.yRot);
        assertEquals(0.0F, state.xRot);
    }
}
