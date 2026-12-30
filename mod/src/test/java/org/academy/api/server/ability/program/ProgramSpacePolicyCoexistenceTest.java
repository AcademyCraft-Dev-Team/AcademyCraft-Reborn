package org.academy.api.server.ability.program;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ProgramSpacePolicyCoexistenceTest {
    @Test
    void singleAuthorityRejectsCompetingAndDuplicateRegistrations() {
        var first = ResourceLocation.fromNamespaceAndPath("academy_test", "policy_alpha");
        var second = ResourceLocation.fromNamespaceAndPath("academy_test", "policy_beta");
        try {
            ProgramSpacePolicy.register(first, player -> false, player -> false, player -> 1L, player -> false);
            assertThrows(IllegalStateException.class, () ->
                    ProgramSpacePolicy.register(second, player -> true, player -> true, player -> 2L, player -> true));

            assertTrue(ProgramSpacePolicy.installed());
            assertTrue(ProgramSpacePolicy.registeredAuthorities().contains(first));
            assertEquals(1, ProgramSpacePolicy.registeredAuthorities().size());
            assertEquals(first, ProgramSpacePolicy.crossingSkill().orElseThrow());
            assertThrows(IllegalStateException.class, () ->
                    ProgramSpacePolicy.register(first, player -> false, player -> false, player -> 3L));
        } finally {
            ProgramSpacePolicy.unregisterForTest(first);
            ProgramSpacePolicy.unregisterForTest(second);
        }
    }
}
