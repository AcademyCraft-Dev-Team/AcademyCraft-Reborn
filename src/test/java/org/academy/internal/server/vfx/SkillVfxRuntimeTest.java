package org.academy.internal.server.vfx;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkillVfxRuntimeTest {
    @Test
    void beamFlashUsesFiredBeamGeometryFromCasterToProjectile() {
        var origin = new Vec3(14, 70.5, -11);
        var target = new Vec3(-5, 64, -3);
        var beam = SkillVfxRuntime.beamFlash(origin, target);

        assertNotNull(beam);
        assertTrue(beam.fired());
        assertFalse(beam.reflected());
        assertEquals(0, beam.delayTicks());
        assertTrue(beam.remainingTicks() > 0);
        assertEquals(origin, beam.position());
        var end = origin.add(Vec3.directionFromRotation(beam.xRot(), beam.yRot()).scale(beam.length()));
        assertTrue(end.distanceTo(target) < 0.005, "Beam endpoint: " + end);
        assertEquals(0, SkillVfxRuntime.distanceSquared(beam, origin.lerp(target, 0.5)), 0.00001);
        assertNull(SkillVfxRuntime.beamFlash(origin, origin));
    }
}
