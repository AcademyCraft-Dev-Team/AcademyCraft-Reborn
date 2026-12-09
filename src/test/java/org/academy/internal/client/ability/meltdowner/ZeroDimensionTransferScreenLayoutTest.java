package org.academy.internal.client.ability.meltdowner;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZeroDimensionTransferScreenLayoutTest {

    @Test
    void frameGeometryAndSidebarModeAreModeIndependent() {
        var wide = ZeroDimensionTransferScreen.computeFrameLayout(640, 360, false);
        assertEquals(480, wide.panelWidth());
        assertEquals(268, wide.panelHeight());
        assertTrue(wide.useSidebar());

        var standard = ZeroDimensionTransferScreen.computeFrameLayout(427, 240, false);
        assertTrue(standard.panelWidth() <= 427 && standard.panelHeight() <= 240);
        assertFalse(standard.useSidebar());

        var compact = ZeroDimensionTransferScreen.computeFrameLayout(320, 180, false);
        assertTrue(compact.panelWidth() <= 320 && compact.panelHeight() <= 180);
        assertFalse(compact.useSidebar());

        var review = ZeroDimensionTransferScreen.computeFrameLayout(640, 360, true);
        assertFalse(review.useSidebar());
    }
}
