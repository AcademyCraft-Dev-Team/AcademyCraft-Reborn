package org.academy.internal.common.world.entity.misaka.protection;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MisakaWeakIdentityMapTest {
    @Test
    void retiredInstanceDoesNotRetireAnEqualReplacement() {
        var map = new MisakaWeakIdentityMap<String, Boolean>();
        var retired = new String("same entity id");
        var replacement = new String("same entity id");
        assertEquals(retired, replacement);
        map.put(retired, true);
        assertTrue(map.containsKey(retired));
        assertFalse(map.containsKey(replacement));
        map.remove(replacement);
        assertEquals(Boolean.TRUE, map.get(retired));
        map.remove(retired);
        assertFalse(map.containsKey(retired));
    }
}
