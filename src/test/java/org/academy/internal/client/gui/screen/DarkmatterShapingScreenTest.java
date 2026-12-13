package org.academy.internal.client.gui.screen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DarkmatterShapingScreenTest {
    @Test
    void batchesUseWholeNumbersAndShowTheFullDiscountedCost() {
        assertEquals(0, DarkmatterBatchSelector.parse(""));
        assertEquals(0, DarkmatterBatchSelector.parse("-1"));
        assertEquals(0, DarkmatterBatchSelector.parse("1.5"));
        assertEquals(0, DarkmatterBatchSelector.parse("123"));
        assertEquals(1, DarkmatterBatchSelector.parse("1"));
        assertEquals(64, DarkmatterBatchSelector.parse("64"));
        assertEquals("12", DarkmatterShapingScreen.formatCost(12));
        assertEquals("12.15", DarkmatterShapingScreen.formatCost(4.5f * .9f * 3));
        assertEquals("10.8", DarkmatterShapingScreen.formatCost(4 * .9f * 3));
    }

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

    @Test
    void shapingLayoutStaysWithinPanelAcrossGuiScales() {
        int[][] viewports = {{640, 360}, {427, 240}, {320, 180}, {256, 192}};
        for (int[] vp : viewports) {
            var lo = DarkmatterShapingScreen.computeLayout(vp[0], vp[1]);
            assertTrue(lo.panelW() <= vp[0], "panelW overflow at " + vp[0] + "x" + vp[1]);
            assertTrue(lo.panelH() <= vp[1], "panelH overflow at " + vp[0] + "x" + vp[1]);
            assertTrue(lo.batchX() - lo.pad() - 10 >= 120);
            assertEquals(lo.panelW() - lo.pad(), lo.batchX() + DarkmatterBatchSelector.WIDTH);
            assertTrue(lo.pad() + lo.leftColW() < lo.leftSepX());
            assertTrue(lo.leftSepX() < lo.midColX());
            assertTrue(lo.midColX() + lo.midColW() < lo.rightSepX());
            assertTrue(lo.rightSepX() < lo.rightColX());
            assertTrue(lo.rightColX() + lo.rightColW() <= lo.panelW() - lo.pad(),
                    "Right column overflows panel at " + vp[0] + "x" + vp[1]);
            assertTrue(lo.listTop() + lo.listHeight() <= lo.bodyBottom());
            assertTrue(lo.bodyBottom() < lo.footerTop());
            assertTrue(lo.paramsY() + lo.paramsHeight() <= lo.bodyBottom(),
                    "Parameters label enters footer at " + vp[0] + "x" + vp[1]);
            assertTrue(lo.blockResistanceY() + 22 <= lo.bodyBottom());
            assertTrue(lo.blockCostY() + 9 <= lo.bodyBottom());
        }
    }

    @Test
    void blockBehaviorLayoutFitsNarrowAndWideViewportsWithoutClippingToggles() {
        int[][] viewports = {{640, 360}, {427, 240}, {320, 180}, {256, 192}, {200, 140}};
        for (int[] vp : viewports) {
            var lo = DarkmatterBlockBehaviorScreen.computeLayout(vp[0], vp[1]);
            assertTrue(lo.frameWidth() <= vp[0], "frameWidth overflow at " + vp[0] + "x" + vp[1]);
            assertTrue(lo.visibleHeight() <= vp[1], "visibleHeight overflow at " + vp[0] + "x" + vp[1]);
            assertTrue(lo.glintToggleX() >= 0 && lo.glintToggleX() + 22 <= lo.scrollWidth(),
                    "glint_toggle clipped at " + vp[0] + "x" + vp[1]);
            assertTrue(lo.jadeToggleX() >= 0 && lo.jadeToggleX() + 22 <= lo.scrollWidth(),
                    "jade_disguise_toggle clipped at " + vp[0] + "x" + vp[1]);
            assertTrue(lo.controlX() + lo.controlWidth() <= lo.scrollWidth(),
                    "Input control overflows scroll viewport at " + vp[0] + "x" + vp[1]);
        }
        assertTrue(DarkmatterBlockBehaviorScreen.computeLayout(640, 360).twoColumns());
        assertFalse(DarkmatterBlockBehaviorScreen.computeLayout(256, 192).twoColumns());
    }
}
