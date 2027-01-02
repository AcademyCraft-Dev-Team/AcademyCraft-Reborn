package org.academy.internal.common.ability.meltdowner.skills.lv3;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.state.AvatarRenderState;
import org.academy.internal.common.ability.meltdowner.skills.lv3.LightShield.Client.ShieldPose;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LightShieldTest {
    @Test
    void hostilePulseDamageUsesPlayerScaling() {
        assertEquals(3.0f, LightShield.calculateDamage(1.0f, 1.0f));
        assertEquals(6.75f, LightShield.calculateDamage(1.5f, 1.5f));
        assertEquals(0.0f, LightShield.calculateDamage(-1.0f, 1.0f));
    }

    @Test
    void firstPersonSwayTakesTheShortestTurnAndStaysSubtle() {
        assertEquals(0, ShieldPose.sway(0));
        assertEquals(ShieldPose.sway(2), ShieldPose.sway(-358));
        assertEquals(-ShieldPose.sway(30), ShieldPose.sway(-30));
        assertTrue(ShieldPose.sway(179) > 0 && ShieldPose.sway(179) <= 3);
    }

    @Test
    void thirdPersonShieldFollowsHeadAroundEyePivot() {
        var state = new AvatarRenderState();
        state.yRot = 45;
        state.xRot = -35;
        var poses = new PoseStack();
        poses.mulPose(Axis.YP.rotationDegrees(180));
        poses.scale(-1, -1, 1);
        poses.translate(0, -0.25, 0);
        ShieldPose.face(poses, state.yRot, state.xRot);
        var center = new Vec3(poses.last().pose().getTranslation(new Vector3f()));
        var expected = Vec3.directionFromRotation(state.xRot, state.yRot).scale(1.4).add(0, 0.25, 0);
        assertTrue(center.distanceTo(expected) < 0.0002);
    }
}
