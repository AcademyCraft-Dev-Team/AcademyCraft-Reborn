package org.academy.internal.common.ability.teleport.targeting;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeleportEntityLookupTest {
    @Test
    void rejectsFiniteCoordinatesThatWouldSaturateAnIntegerConversion() {
        for (double value : new double[]{Double.MAX_VALUE, -Double.MAX_VALUE,
                (double) Integer.MAX_VALUE * 16, (double) Integer.MIN_VALUE * 16}) {
            assertNull(TeleportEntityLookup.sectionWindow(new Vec3(value, 64, 0)));
            assertNull(TeleportEntityLookup.sectionWindow(new Vec3(0, value, 0)));
            assertNull(TeleportEntityLookup.sectionWindow(new Vec3(0, 64, value)));
        }
    }

    @Test
    void rejectsCoordinatesWhoseSectionPackingWouldWrapToAnotherLocation() {
        double horizontalLimit = (1 << 21) * 16.0;
        double verticalLimit = (1 << 19) * 16.0;
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(horizontalLimit, 64, 0)));
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(-horizontalLimit, 64, 0)));
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(0, verticalLimit, 0)));
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(0, -verticalLimit, 0)));
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(0, 64, horizontalLimit)));
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(0, 64, -horizontalLimit)));
        assertNotNull(TeleportEntityLookup.sectionWindow(
                new Vec3(horizontalLimit - 2, verticalLimit - 2, -horizontalLimit + 1)));
    }

    @Test
    void negativeAndPositiveSectionBoundariesRemainStrictlyBounded() {
        var window = TeleportEntityLookup.sectionWindow(new Vec3(16, 64, -16));
        assertNotNull(window);
        assertEquals(0, window.x().minimum());
        assertEquals(3, window.y().minimum());
        assertEquals(-2, window.z().minimum());
        assertEquals(8, window.x().count() * window.y().count() * window.z().count());
        for (double coordinate : new double[]{-30_000_000, -16.01, -1, -0.01, 0, 0.01, 1, 15.99, 30_000_000}) {
            var sample = TeleportEntityLookup.sectionWindow(new Vec3(coordinate, -64, coordinate));
            assertNotNull(sample);
            assertTrue(sample.x().count() >= 1 && sample.x().count() <= 2);
            assertTrue(sample.y().count() >= 1 && sample.y().count() <= 2);
            assertTrue(sample.z().count() >= 1 && sample.z().count() <= 2);
        }
    }

    @Test
    void nonFiniteAddressesDoNotReachAWorldLookup() {
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(Double.NaN, 64, 0)));
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(0, Double.POSITIVE_INFINITY, 0)));
        assertNull(TeleportEntityLookup.sectionWindow(new Vec3(0, 64, Double.NEGATIVE_INFINITY)));
    }
}
