package org.academy.internal.common.ability.program;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.server.ability.program.PrecisionOperationAreas.Sphere;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CrossingTheAbyssProjectionTest {
    @Test
    void routesDistantAndCrossDimensionAddressesWithoutTruncatingCoordinates() {
        var home = ResourceLocation.parse("minecraft:overworld");
        var other = ResourceLocation.parse("minecraft:the_nether");
        var area = new ProgramReach.Area(List.of(new Sphere(Vec3.ZERO, 128)));
        assertFalse(ProgramProjection.remote(home, new ProgramWorldPosition(home, 100, 0, 0), area));
        assertTrue(ProgramProjection.remote(home, new ProgramWorldPosition(other, 0, 0, 0), area));
        for (var distance : List.of(129, 2048, 1_000_000, 29_999_000)) {
            var address = new ProgramWorldPosition(home, distance, 80, 0);
            assertTrue(ProgramProjection.remote(home, address, area));
            assertEquals((double) distance, address.x());
        }
    }
}
