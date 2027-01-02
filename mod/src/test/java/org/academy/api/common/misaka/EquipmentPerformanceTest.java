package org.academy.api.common.misaka;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EquipmentPerformanceTest {
    @Test
    void cpUsesActualRateAndServerConversion() {
        assertEquals(200, EquipmentPerformance.cpCapacity(100, 2));
        assertEquals(50, EquipmentPerformance.cpCapacity(100, 0.5f));
        assertEquals(0, EquipmentPerformance.cpCapacity(Float.NaN, 2));
        assertEquals(0, EquipmentPerformance.cpCapacity(-1, 2));
    }

    @Test
    void physicalBoostGrowsWithDiminishingReturns() {
        assertEquals(0, EquipmentPerformance.physicalPoints(0));
        assertEquals(200, EquipmentPerformance.physicalPoints(200));
        assertEquals(333.333333, EquipmentPerformance.physicalPoints(1000), 0.00001);
        assertTrue(EquipmentPerformance.physicalPoints(400) - EquipmentPerformance.physicalPoints(200)
                < EquipmentPerformance.physicalPoints(200));
    }

    @Test
    void exhaustionComparesEachNaturalStatIndependentlyAndCaps() {
        assertEquals(0, EquipmentPerformance.excessExhaustionPerTick(100, 100, 200));
        assertEquals(0.005f, EquipmentPerformance.excessExhaustionPerTick(100, 50, 200), 0.000001);
        assertEquals(0.015f, EquipmentPerformance.excessExhaustionPerTick(100, 0, 50), 0.000001);
        assertEquals(0.2f, EquipmentPerformance.excessExhaustionPerTick(10_000, 0, 0));
    }

    @Test
    void gogglesRequireComputeAndCapTheirRange() {
        assertEquals(0, EquipmentPerformance.lockRange(0));
        assertEquals(24, EquipmentPerformance.lockRange(25));
        assertEquals(32, EquipmentPerformance.lockRange(1000));
    }
}
