package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.PrimitiveTopology;
import org.academy.api.client.render.cut.CutTriangle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CutVertexCaptureTest {
    @Test
    void delayedVertexAttributesAndCubeBoundariesSurviveCapture() {
        var triangles = new ArrayList<CutTriangle>();
        var components = new AtomicInteger();
        var capture = new CutVertexCapture(triangles, 7, PrimitiveTopology.QUADS, components::getAndIncrement);
        for (int cube = 0; cube < 2; cube++) {
            CutVertexCapture.beginComponent(capture);
            for (var xy : new float[][]{{0, 0}, {1, 0}, {1, 1}, {0, 1}}) {
                capture.addVertex(xy[0] + cube, xy[1], 2).setColor(0x804488CC)
                        .setUv(xy[0], xy[1]).setLight(0x00E000A0).setOverlay(0x00030006).setNormal(0, 0, 1);
            }
        }
        capture.finish();
        assertEquals(4, triangles.size());
        assertNotEquals(triangles.get(0).componentId(), triangles.get(2).componentId());
        assertEquals(7, triangles.getFirst().materialId());
        assertEquals(0x804488CC, triangles.getFirst().a().color());
        assertEquals(0x00E000A0, triangles.getFirst().a().light());
        assertEquals(6, triangles.getFirst().a().overlay() & 0xFFFF);
        assertEquals(1, triangles.getFirst().c().u());
        assertEquals(1, triangles.getFirst().c().v());
    }

    @Test
    void partialOrUnsupportedGeometryCannotBecomeAReplacement() {
        var capture = new CutVertexCapture(new ArrayList<>(), 0, PrimitiveTopology.QUADS, () -> 0);
        capture.addVertex(0, 0, 0).setColor(-1);
        assertThrows(IllegalArgumentException.class, capture::finish);
        assertThrows(IllegalArgumentException.class, () -> new CutVertexCapture(
                new ArrayList<>(), 0, PrimitiveTopology.LINES, () -> 0));
    }
}
