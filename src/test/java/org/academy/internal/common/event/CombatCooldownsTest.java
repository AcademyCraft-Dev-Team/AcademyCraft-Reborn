package org.academy.internal.common.event;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatCooldownsTest {
    @Test
    void allClocksExpireWithoutAnotherHit() {
        for (int interval : new int[]{10, 20, 100}) {
            var table = new CombatCooldowns.Deadlines<Integer>(interval);
            for (int key = 0; key < 10000; key++) assertTrue(table.acquire(key, 1000));
            assertFalse(table.acquire(5, 999 + interval));
            table.advance(1000 + interval);
            assertEquals(0, table.size());
            assertTrue(table.acquire(5, 1000 + interval));
            assertTrue(table.acquire(5, 0));
            assertTrue(table.acquire(6, 0));
            table.remove(key -> key == 5);
            assertTrue(table.acquire(5, 1));
            assertFalse(table.acquire(6, 1));
        }
    }
}
