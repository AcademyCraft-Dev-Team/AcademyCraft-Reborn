package org.academy.internal.common.ability.teleport.effect;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NeedleDamageTest {
    @Test
    void halfHealthFromMixedHitsPinsForTwoHundredTicks() {
        var first = NeedleDamage.Progress.EMPTY.add(NeedleDamage.finalDamage(6.0f), 40, 8);
        assertEquals(9.0f, first.damage());
        assertEquals(0, first.pinnedUntil());
        var pinned = first.add(11, 40, 13);
        assertEquals(213, pinned.pinnedUntil());
        assertEquals(0, pinned.damage());
        assertEquals(213, pinned.add(1, 40, 30).pinnedUntil());
    }

    @Test
    void excessDamageCarriesOverAndRejectedHitsCannotRefreshPin() {
        var pinned = NeedleDamage.Progress.EMPTY.add(13.5f, 20, 50);
        assertEquals(3.5f, pinned.damage());
        assertSame(pinned, pinned.add(0, 20, 70));
        assertSame(pinned, pinned.add(Float.NaN, 20, 70));
        assertSame(pinned, pinned.add(1, 0, 70));
        assertEquals(270, pinned.add(6.5f, 20, 70).pinnedUntil());
        assertEquals(0.0f, NeedleDamage.finalDamage(Float.POSITIVE_INFINITY));
    }
}
