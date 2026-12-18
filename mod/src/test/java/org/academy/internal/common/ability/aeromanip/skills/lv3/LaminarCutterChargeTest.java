package org.academy.internal.common.ability.aeromanip.skills.lv3;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LaminarCutterChargeTest {
    @Test
    void laterChargeTiersWidenAndStrengthenTheBlade() {
        assertEquals(2.5, LaminarCutter.Server.bladeHalfWidth(AeromanipChargeTier.INSTANT));
        assertEquals(4.0, LaminarCutter.Server.bladeHalfWidth(AeromanipChargeTier.HALF));
        assertEquals(6.0f, LaminarCutter.Server.baseDamage(AeromanipChargeTier.INSTANT));
        assertEquals(10.0f, LaminarCutter.Server.baseDamage(AeromanipChargeTier.HALF));
        assertEquals(20.0f, LaminarCutter.Server.baseDamage(AeromanipChargeTier.FULL));
        assertEquals(0.55, LaminarCutter.Server.knockback(AeromanipChargeTier.INSTANT));
        assertEquals(1.25, LaminarCutter.Server.knockback(AeromanipChargeTier.FULL));
    }

    @Test
    void bladeRightAxisStaysHorizontalAndPerpendicularToCast() {
        var facingEast = LaminarCutter.Server.bladeRight(new Vec3(1.0, 0.0, 0.0));
        var facingSouthAndDown = new Vec3(0.0, -0.6, 0.8).normalize();
        var slopedRight = LaminarCutter.Server.bladeRight(facingSouthAndDown);

        assertEquals(0.0, facingEast.x, 1.0e-8);
        assertEquals(0.0, facingEast.y, 1.0e-8);
        assertEquals(1.0, facingEast.z, 1.0e-8);
        assertEquals(0.0, slopedRight.y, 1.0e-8);
        assertEquals(0.0, slopedRight.dot(facingSouthAndDown), 1.0e-8);
        assertEquals(1.0, slopedRight.length(), 1.0e-8);
    }

    @Test
    void configuredPlaneDirectionIsProjectedAroundAttackAxis() {
        var attack = new Vec3(0.0, 0.0, 1.0);
        var bladeRight = LaminarCutter.Server.bladeRight(
                attack, new Vec3(1.0, 1.0, 1.0));

        assertEquals(Math.sqrt(0.5), bladeRight.x, 1.0e-8);
        assertEquals(Math.sqrt(0.5), bladeRight.y, 1.0e-8);
        assertEquals(0.0, bladeRight.z, 1.0e-8);
        assertEquals(0.0, bladeRight.dot(attack), 1.0e-8);
    }

    @Test
    void verticalAndTiltedBladesMatchTargetsAcrossFullHalfWidth() {
        var origin = Vec3.ZERO;
        var direction = new Vec3(0.0, 0.0, 1.0);
        var verticalRight = new Vec3(0.0, 1.0, 0.0);
        var verticalNormal = direction.cross(verticalRight).normalize();
        var highTarget = new AABB(-0.3, 3.0, 10.0, 0.3, 3.9, 10.6);
        var farSideTarget = new AABB(2.5, 0.0, 10.0, 3.1, 1.8, 10.6);

        assertTrue(LaminarCutter.Server.intersectsBladeBounds(
                highTarget, origin, direction, verticalRight, verticalNormal, 24.0, 4.0));
        assertFalse(LaminarCutter.Server.intersectsBladeBounds(
                farSideTarget, origin, direction, verticalRight, verticalNormal, 24.0, 4.0));
    }
}
