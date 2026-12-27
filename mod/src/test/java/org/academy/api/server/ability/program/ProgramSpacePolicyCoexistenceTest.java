package org.academy.api.server.ability.program;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ProgramSpacePolicyCoexistenceTest {
    @Test
    void distinctAuthoritiesCoexistWhileDuplicateIdsAreRejected() {
        var first = ResourceLocation.fromNamespaceAndPath("academy_test", "policy_alpha");
        var second = ResourceLocation.fromNamespaceAndPath("academy_test", "policy_beta");
        try {
            ProgramSpacePolicy.register(first, player -> false, player -> false, player -> 1L, player -> false);
            ProgramSpacePolicy.register(second, player -> false, player -> false, player -> 2L, player -> false);

            assertTrue(ProgramSpacePolicy.installed());
            assertTrue(ProgramSpacePolicy.registeredAuthorities().contains(first));
            assertTrue(ProgramSpacePolicy.registeredAuthorities().contains(second));
            assertThrows(IllegalStateException.class, () ->
                    ProgramSpacePolicy.register(first, player -> false, player -> false, player -> 3L));
        } finally {
            ProgramSpacePolicy.unregisterForTest(first);
            ProgramSpacePolicy.unregisterForTest(second);
        }
    }
}
