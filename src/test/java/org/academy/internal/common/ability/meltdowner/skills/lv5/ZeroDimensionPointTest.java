package org.academy.internal.common.ability.meltdowner.skills.lv5;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ZeroDimensionPointTest {
    @Test void damageUsesCurrentHealthInsteadOfMaximumHealth() {
        assertEquals(70, ZeroDimensionPoint.calculateDamage(100));
        assertEquals(40, ZeroDimensionPoint.calculateDamage(40));
        assertEquals(25, ZeroDimensionPoint.calculateDamage(10));
        assertEquals(20, ZeroDimensionPoint.calculateDamage(0));
        assertEquals(0, ZeroDimensionPoint.calculateDamage(Float.NaN));
        assertEquals(0, ZeroDimensionPoint.calculateDamage(-1));
    }
}
