package org.academy.internal.client.render.vfx;

import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.vector.WingBladeGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WingSlashVisualGeometryTest {
    @Test void nearAndFarFeatherRootsStayOffTheEyeRayAndAheadOfTheNearPlane() {
        for (double range : new double[]{.25, .75, 2, 32}) {
            for (int blade = 0; blade < WingBladeGeometry.BLADE_COUNT; blade++) {
                var tip = WingBladeGeometry.slashPoint(Vec3.ZERO, new Vec3(0, 0, 1), blade, .5, range);
                var root = WingSlashVisualGeometry.root(Vec3.ZERO, tip, blade);
                assertTrue(root.y < 0, "Feather root must sit below the eye");
                assertTrue(root.dot(tip.normalize()) >= .099, "Root remains ahead of the near clip plane");
                // A camera at the origin cannot collapse this root/tip sheet to a single radial line.
                assertTrue(root.cross(tip).length() > .05);
                assertTrue(root.distanceTo(Vec3.ZERO) < .85);
            }
        }
    }

    @Test void rootsTranslateWithTheCastAndVerticalAimRemainsFinite() {
        var eye = new Vec3(120, 80, -30);
        var tip = new Vec3(0, 0, 2);
        assertEquals(0, WingSlashVisualGeometry.root(eye, eye.add(tip), 0)
                .distanceTo(eye.add(WingSlashVisualGeometry.root(Vec3.ZERO, tip, 0))), 1.0E-8);
        assertTrue(Double.isFinite(WingSlashVisualGeometry.root(eye, eye.add(0, 2, 0), 2).lengthSqr()));
        assertEquals(eye, WingSlashVisualGeometry.root(eye, eye, 0));
    }
}
