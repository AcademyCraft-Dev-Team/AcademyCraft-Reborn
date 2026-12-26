package org.academy.internal.common.ability.electromaster.skills.lv3;

import org.academy.internal.client.ability.electromaster.mine.OreGeometry;
import org.academy.internal.client.ability.electromaster.mine.OreScanCache;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MineDetectTest {
    @Test
    void scanRequiresAnAnchorBeforeQueryingChunks() {
        var cache = new OreScanCache();
        var source = new OreScanCache.Source() {
            int visits;

            @Override
            public boolean loaded(OreScanCache.CellPos cell) {
                visits++;
                return false;
            }

            @Override
            public boolean empty(OreScanCache.CellPos cell) {
                throw new AssertionError();
            }

            @Override
            public OreGeometry read(int x, int y, int z) {
                throw new AssertionError();
            }
        };
        assertThrows(IllegalStateException.class, () -> cache.scan(source, 1, Long.MAX_VALUE, () -> 0));
        assertEquals(0, source.visits);
        cache.moveTo(11, 66, 4, 32);
        cache.scan(source, 1, Long.MAX_VALUE, () -> 0);
        assertTrue(source.visits > 0);
    }

    @Test
    void scanUsesAClosedSphere() {
        assertTrue(MineDetect.isInsideScanRadius(64, 0, 0));
        assertTrue(MineDetect.isInsideScanRadius(32, 32, 32));
        assertFalse(MineDetect.isInsideScanRadius(64, 1, 0));
    }

    @Test
    void fallbackRecognizesCommonOreNamingPatterns() {
        assertTrue(MineDetect.isOrePath("deepslate_iron_ore"));
        assertTrue(MineDetect.isOrePath("ore_copper"));
        assertTrue(MineDetect.isOrePath("rich_ore_cluster"));
        assertFalse(MineDetect.isOrePath("oreganized_crystal"));
    }
}
