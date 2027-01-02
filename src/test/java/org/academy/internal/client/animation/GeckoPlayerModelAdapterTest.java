package org.academy.internal.client.animation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GeckoPlayerModelAdapterTest {
    private static final float EPSILON = 0.0001f;

    @Test
    void capeFollowsTheTorsoWithoutAddingTheSameForwardLeanTwice() {
        float degree = (float) Math.PI / 180.0f;
        assertEquals(81 * degree, GeckoPlayerModelAdapter.capePitch(81 * degree, 0), EPSILON);
        assertEquals(8.5f * degree, GeckoPlayerModelAdapter.capePitch(81 * degree, 72.5f * degree), EPSILON);
        assertEquals(6 * degree, GeckoPlayerModelAdapter.capePitch(35 * degree, 72.5f * degree), EPSILON);
        assertEquals(2 * degree, GeckoPlayerModelAdapter.capePitch(2 * degree, 20 * degree), EPSILON);
        assertEquals(35 * degree, GeckoPlayerModelAdapter.capePitch(35 * degree, -10 * degree), EPSILON);
    }

    @Test
    void leavesTheRootUnchangedWithoutRotation() {
        var compensation = GeckoPlayerModelAdapter.rootPivotCompensation(0.0f, 0.0f, 0.0f);

        assertEquals(0.0f, compensation.x, EPSILON);
        assertEquals(0.0f, compensation.y, EPSILON);
        assertEquals(0.0f, compensation.z, EPSILON);
    }

    @Test
    void rotatesTheVanillaRootAroundTheGeckoFeetPivot() {
        var compensation = GeckoPlayerModelAdapter.rootPivotCompensation(
                (float) (Math.PI / 2.0), 0.0f, 0.0f);

        assertEquals(0.0f, compensation.x, EPSILON);
        assertEquals(GeckoPlayerModelAdapter.ROOT_PIVOT_Y, compensation.y, EPSILON);
        assertEquals(-GeckoPlayerModelAdapter.ROOT_PIVOT_Y, compensation.z, EPSILON);
    }
}
