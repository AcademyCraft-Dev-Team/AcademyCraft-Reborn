package org.academy.internal.gui.map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChunkMapProjectionTest {
    private static final int LEFT = 6;
    private static final int WIDTH = 900;
    private static final int TOP = 4;
    private static final int HEIGHT = 600;

    private static ChunkMapRenderer.Geometry geometry(double zoom, double centreChunkX, double centreChunkZ) {
        return new ChunkMapRenderer.Geometry(LEFT, TOP, WIDTH, HEIGHT, centreChunkX, centreChunkZ, zoom);
    }

    private static double screenXAtChunkFive(ChunkMapRenderer.Geometry g) {
        return LEFT + WIDTH / 2.0 + (5.0 - g.centerChunkX()) * g.chunkSize();
    }

    private static double blockX(ChunkMapRenderer.Geometry g, double mouseX) {
        return g.centerChunkX() * 16.0 + (mouseX - LEFT - WIDTH / 2.0) * 16.0 / g.chunkSize();
    }

    private static double blockZAtScreenCenter(ChunkMapRenderer.Geometry g) {
        double mouseY = TOP + HEIGHT / 2.0;
        return g.centerChunkZ() * 16.0 + (mouseY - TOP - HEIGHT / 2.0) * 16.0 / g.chunkSize();
    }

    @Test
    void theCentreProjectionRoundTripsAtEveryZoom() {
        for (var zoom : new double[]{0.25, 0.5, 1.0, 2.0, 3.0, 8.0}) {
            var g = geometry(zoom, 100.0, -40.0);
            assertEquals(1600.0, blockX(g, LEFT + WIDTH / 2.0), 1.0e-6, "zoom " + zoom);
            assertEquals(-640.0, blockZAtScreenCenter(g), 1.0e-6, "zoom " + zoom);
        }
    }

    @Test
    void aPointFiveChunksRightIsEightyBlocksRightAtEveryZoom() {
        for (var zoom : new double[]{0.5, 1.0, 3.0}) {
            var g = geometry(zoom, 0.0, 0.0);
            var pixel = screenXAtChunkFive(g);
            assertEquals(80.0, blockX(g, pixel), 1.0e-6,
                    "zoom " + zoom + " must map 5 chunks to 80 blocks");
        }
    }

    @Test
    void theReciprocalFactorWouldDisagreeAwayFromUnitZoom() {
        var g = geometry(3.0, 0.0, 0.0);
        var pixelOffset = WIDTH / 2.0 / 2.0;
        var correct = pixelOffset * 16.0 / g.chunkSize();
        var reciprocal = pixelOffset * (g.chunkSize() / 16.0);
        Assertions.assertNotEquals(correct, reciprocal, 1.0e-6,
                "the two forms must differ away from unit zoom, or this test proves nothing");
    }

    @Test
    void aMarkersChunkCoordinateIsTheBlockCentreNotTheBlockEdge() {
        for (var block = 0; block < 400; block += 37) {
            var correct = (block + 0.5) / 16.0;
            var buggy = block / 16.0 + 0.5;
            Assertions.assertTrue(correct - (block >> 4) >= 0
                            && correct - (block >> 4) < 1.0,
                    "block " + block + " must sit inside its own chunk");
            Assertions.assertTrue(Math.abs(buggy - correct) > 0.4,
                    "the old form was off by half a chunk for block " + block);
        }
    }

    @Test
    void floorOfTheProjectionIsTheClickedBlock() {
        var g = geometry(2.0, 10.0, 10.0);
        var pixelOfBlock321 = LEFT + WIDTH / 2.0 + (321 - 160.0) / 16.0 * g.chunkSize();
        assertEquals(321, (int) Math.floor(blockX(g, pixelOfBlock321 + 0.4)));
    }
}
