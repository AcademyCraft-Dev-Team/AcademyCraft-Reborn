package org.academy.internal.common.sublevel;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.structure.StructureRef;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SubLevelTerrainBreakReferenceTest {
    private static final ResourceLocation HOST = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");

    @Test
    void hostTerrainSweepAcceptsBothBackendIdentities() {
        for (var backend : new String[]{"sublevel", "foreign"}) {
            var reference = new StructureRef(UUID.randomUUID(), HOST,
                    ResourceLocation.fromNamespaceAndPath("academy", backend), 1);
            assertDoesNotThrow(() -> SubLevelTerrainBreakPolicy.requireReference(HOST, reference));
        }
    }

    @Test
    void missingOrForeignHostIdentityIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> SubLevelTerrainBreakPolicy.requireReference(HOST, null));
        var reference = new StructureRef(UUID.randomUUID(),
                ResourceLocation.fromNamespaceAndPath("minecraft", "the_nether"),
                ResourceLocation.fromNamespaceAndPath("academy", "foreign"), 1);
        assertThrows(IllegalArgumentException.class,
                () -> SubLevelTerrainBreakPolicy.requireReference(HOST, reference));
    }
}
