package org.academy.api.client.hud.ability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ToggleStatusHudTest {
    @Test
    void columnsFitAtDifferentHudScales() {
        for (float scale : new float[]{0.5f, 1, 1.5f, 2}) {
            int rows = ToggleStatusHud.rowsPerColumn(240, scale);
            assertTrue(rows >= 5);
            assertTrue((17 * rows - 2) * scale <= 224);
            assertTrue((17 * (rows + 1) - 2) * scale > 224);
        }
    }
}
