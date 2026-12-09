package org.academy.internal.client.ability.mentalout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrecisionEditorGeometryTest {
    @Test
    void narrowLayoutRetainsFiveNodeColumns() {
        var layout = PrecisionEditorGeometry.layout(480, 270);
        var columns = (layout.canvasW() + 8) / (PrecisionOperationScreen.NODE_W + 8);
        var rows = (layout.canvasH() + 8) / (PrecisionOperationScreen.MIN_NODE_H + 8);

        assertTrue(layout.compactLeft());
        assertTrue(layout.compactRight());
        assertTrue(columns >= 5);
        assertTrue(rows >= 4);
    }

    @Test
    void normalLayoutRetainsSixNodeColumns() {
        var layout = PrecisionEditorGeometry.layout(854, 480);
        var columns = (layout.canvasW() + 8) / (PrecisionOperationScreen.NODE_W + 8);

        assertTrue(columns >= 6);
    }

    @Test
    void cursorCenteredZoomKeepsGraphPointStable() {
        var graphX = PrecisionEditorGeometry.screenToGraph(230.0, 20.0, 15.0, 1.0);
        var graphY = PrecisionEditorGeometry.screenToGraph(140.0, 30.0, -5.0, 1.0);
        var view = PrecisionEditorGeometry.zoomAt(230.0, 140.0, 20.0, 30.0,
                15.0, -5.0, 1.0, 1.5);

        assertEquals(graphX, PrecisionEditorGeometry.screenToGraph(
                230.0, 20.0, view.panX(), view.zoom()), 0.00001);
        assertEquals(graphY, PrecisionEditorGeometry.screenToGraph(
                140.0, 30.0, view.panY(), view.zoom()), 0.00001);
    }

    @Test
    void zoomIsClampedToEditorLimits() {
        assertEquals(PrecisionOperationScreen.MIN_ZOOM,
                PrecisionEditorGeometry.zoomAt(0, 0, 0, 0, 0, 0, 1.0, 0.1).zoom());
        assertEquals(PrecisionOperationScreen.MAX_ZOOM,
                PrecisionEditorGeometry.zoomAt(0, 0, 0, 0, 0, 0, 1.0, 4.0).zoom());
        assertTrue(PrecisionOperationScreen.MIN_ZOOM <= 0.2,
                "Canvas must allow zooming out far enough to inspect large graphs");
    }

    @Test
    void manualSidebarCollapseExpandsCanvasOnWideScreens() {
        var expanded = PrecisionEditorGeometry.layout(960, 540, false, false);
        assertFalse(expanded.compactLeft());
        assertFalse(expanded.compactRight());
        assertEquals(112, expanded.leftW());
        assertEquals(128, expanded.rightW());

        var leftCollapsed = PrecisionEditorGeometry.layout(960, 540, true, false);
        assertFalse(leftCollapsed.compactLeft());
        assertEquals(18, leftCollapsed.leftW());
        assertEquals(128, leftCollapsed.rightW());
        assertTrue(leftCollapsed.canvasW() > expanded.canvasW() + 80);

        var bothCollapsed = PrecisionEditorGeometry.layout(960, 540, true, true);
        assertFalse(bothCollapsed.compactLeft());
        assertFalse(bothCollapsed.compactRight());
        assertEquals(18, bothCollapsed.leftW());
        assertEquals(18, bothCollapsed.rightW());
        assertTrue(bothCollapsed.canvasW() > leftCollapsed.canvasW() + 100);
    }

    @Test
    void stepZoomAndAdaptiveGridRemainSmoothAtLowZoom() {
        double z = 1.0;
        for (int i = 0; i < 30; i++) {
            double next = PrecisionEditorGeometry.stepZoom(z, -1.0);
            assertTrue(next <= z);
            assertTrue(next >= PrecisionOperationScreen.MIN_ZOOM);
            z = next;
        }
        assertEquals(PrecisionOperationScreen.MIN_ZOOM, z, 1e-6);
        assertEquals(16, PrecisionEditorGeometry.gridStep(1.0));
        assertTrue(PrecisionEditorGeometry.gridStep(0.15) >= 64);
        assertTrue(PrecisionEditorGeometry.wireThickness(0.15) >= 2);
        assertEquals(1, PrecisionEditorGeometry.wireThickness(1.0));
    }

    @Test
    void reverseDragProducesNormalizedSelectionBounds() {
        var bounds = PrecisionEditorGeometry.selectionBounds(120, 90, 20, 30);

        assertEquals(20, bounds.left());
        assertEquals(30, bounds.top());
        assertEquals(120, bounds.right());
        assertEquals(90, bounds.bottom());
        assertTrue(bounds.exceeds(3));
    }

    @Test
    void selectionBoundsIncludeIntersectingNodesOnly() {
        var bounds = PrecisionEditorGeometry.selectionBounds(10, 10, 80, 60);

        assertTrue(bounds.intersects(70, 50, 20, 20));
        assertTrue(bounds.intersects(10, 10, 1, 1));
        assertFalse(bounds.intersects(81, 61, 20, 20));
    }

    @Test
    void wireCullingKeepsCrossingSegmentsButRejectsEmptyCorners() {
        var bounds = PrecisionEditorGeometry.selectionBounds(10, 10, 80, 60);

        assertTrue(bounds.intersectsWire(-40, 35, 120, 35));
        assertTrue(bounds.intersectsWire(100, 90, -10, -20));
        assertFalse(bounds.intersectsWire(-120, 30, -20, 50));
        assertFalse(bounds.intersectsWire(-10, -20, 200, 90));
    }
}
