package org.academy.internal.common.world.level.block.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnergyRateTest {
    @Test
    void totalsOnlyIncludeTheLastTwentyCompleteTicks() {
        var input = new EnergyRate();
        var output = new EnergyRate();
        for (int tick = 0; tick < 40; tick++) {
            input.record(tick, 500);
            input.record(tick, 300);
            output.record(tick, 800);
        }
        assertEquals(800, input.total(40) / EnergyRate.WINDOW);
        assertEquals(800, output.total(40) / EnergyRate.WINDOW);
        input.record(40, 20_000);
        assertEquals(16_000, input.total(40));
        assertEquals(35_200, input.total(41));
        assertEquals(20_000, input.total(60));
        assertEquals(0, input.total(61));
        input.record(120, 1);
        assertEquals(1, input.total(121));
    }

    @Test
    void fullStorageAndMissingGenerationAreDistinct() {
        var rate = new EnergyRate();
        rate.recordGeneration(0, 900, 1000, 1000);
        assertEquals(100, rate.total(1));
        rate.recordGeneration(1, 1000, 1000, 1000);
        assertTrue(rate.storageFull());
        rate.recordGeneration(2, 0, 0, 1000);
        assertFalse(rate.storageFull());
        assertEquals(100, rate.total(3));
    }
}
