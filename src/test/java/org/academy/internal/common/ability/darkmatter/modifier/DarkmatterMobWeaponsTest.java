package org.academy.internal.common.ability.darkmatter.modifier;

import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DarkmatterMobWeaponsTest {
    @Test
    void nativeMeleeReplacesBaseExceptForMaceSmash() {
        assertEquals(11.0f, DarkmatterMobWeapons.shapedDamage(9, DarkmatterShape.SWORD, true, 2));
        assertEquals(13.0f, DarkmatterMobWeapons.shapedDamage(9, DarkmatterShape.MACE, true, 2));
    }

    @Test
    void coatingAndProjectilesKeepBaseDamageAndUseOnlyStoredPhase() {
        assertEquals(13.0f, DarkmatterMobWeapons.shapedDamage(9, DarkmatterShape.TOOL, false, 2));
        assertEquals(7.0f, DarkmatterMobWeapons.shapedDamage(3, DarkmatterShape.BOW, false, 2));
        assertEquals(3.0f, DarkmatterMobWeapons.shapedDamage(3, DarkmatterShape.ARROW, false, 0));
        assertEquals(6.0f, DarkmatterShaping.Server.enchantmentDamage(0));
        assertEquals(10.0f, DarkmatterShaping.Server.enchantmentDamage(5));
    }
}
