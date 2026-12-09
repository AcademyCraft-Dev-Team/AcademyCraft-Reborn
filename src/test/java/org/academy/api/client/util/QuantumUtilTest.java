package org.academy.api.client.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantumUtilTest {
    @Test
    void skipsSpectatorCreativeAndDeadTargets() {
        assertTrue(QuantumUtil.shouldSkipQuantum(true, true, false));
        assertTrue(QuantumUtil.shouldSkipQuantum(true, false, true));
        assertTrue(QuantumUtil.shouldSkipQuantum(true, true, true));
        assertTrue(QuantumUtil.shouldSkipQuantum(false, false, false));
        assertFalse(QuantumUtil.shouldSkipQuantum(true, false, false));
    }

    @Test
    void handlesNullTargetsSafely() {
        assertTrue(QuantumUtil.isImmuneTarget(null));
        assertDoesNotThrow(() -> QuantumUtil.enableQuantum(null, 0.5f, 0x3366FF));
    }
}
