package org.academy.internal.common.ability.meltdowner.skills.lv5;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ZeroDimensionPointTest {
    @Test void bladeRollUsesOnlyTheNormalPerpendicularToTheShot() {
        var forward = new Vec3(0, 0, 1);
        var across = ZeroDimensionPoint.Server.bladeAcross(forward, new Vec3(1, 0, 8), 0);
        assertNotNull(across);
        assertEquals(1.0, forward.cross(across).x, 1.0e-8);
        assertNull(ZeroDimensionPoint.Server.bladeAcross(forward, forward, 0));
        assertNull(ZeroDimensionPoint.Server.bladeAcross(forward, Vec3.ZERO, 0));
        assertEquals(-1.0, ZeroDimensionPoint.Server.bladeAcross(forward, null, 0).x, 1.0e-8);
        var vertical = new Vec3(0, 1, 0);
        var fallback = ZeroDimensionPoint.Server.bladeAcross(vertical, null, 30);
        assertEquals(0.0, fallback.dot(vertical), 1.0e-8);
        assertEquals(1.0, fallback.length(), 1.0e-5);
    }

    @Test void damageUsesCurrentHealthInsteadOfMaximumHealth() {
        assertEquals(70, ZeroDimensionPoint.calculateDamage(100));
        assertEquals(40, ZeroDimensionPoint.calculateDamage(40));
        assertEquals(25, ZeroDimensionPoint.calculateDamage(10));
        assertEquals(20, ZeroDimensionPoint.calculateDamage(0));
        assertEquals(0, ZeroDimensionPoint.calculateDamage(Float.NaN));
        assertEquals(0, ZeroDimensionPoint.calculateDamage(-1));
    }
}
