package org.academy.internal.client.gui.screen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DarkmatterShapingScreenTest {
    @Test
    void blockPropertiesAcceptExactDecimalsAndRejectInvalidNumbers() {
        assertEquals(4.25f, DarkmatterShapingScreen.parseBlockNumber("4.25", 0, 50));
        assertEquals(4.25f, DarkmatterShapingScreen.parseBlockNumber("4,25", 0, 50));
        assertNull(DarkmatterShapingScreen.parseBlockNumber("", 0, 50));
        assertNull(DarkmatterShapingScreen.parseBlockNumber("NaN", 0, 50));
        assertNull(DarkmatterShapingScreen.parseBlockNumber("50.01", 0, 50));
    }

    @Test
    void modifierTooltipWidthStaysInsideSmallScreens() {
        assertEquals(180, DarkmatterShapingScreen.modifierTooltipTextWidth(640));
        assertEquals(96, DarkmatterShapingScreen.modifierTooltipTextWidth(120));
        assertEquals(1, DarkmatterShapingScreen.modifierTooltipTextWidth(20));
    }
}
