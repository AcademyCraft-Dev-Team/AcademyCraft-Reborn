package org.academy.internal.common.structure;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureBackendStatus;
import org.academy.internal.common.structure.space.NativeStructureManifest;
import org.academy.internal.common.structure.space.NativeStructureDimensions;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StructureBackendRouterTest {
    @Test
    void hostWorldAndPlotsDoNotShareTheNativeSlotPool() {
        var host = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld"));
        var plots = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("academy:sublevel_plots"));
        assertFalse(NativeStructureDimensions.isStorageLevel(host));
        assertTrue(NativeStructureDimensions.isStorageLevel(plots));
        assertTrue(NativeStructureDimensions.isPlotLevel(plots));
        for (int slot = 0; slot < 4; slot++) {
            var key = NativeStructureDimensions.slotKey(slot);
            assertTrue(NativeStructureDimensions.isStorageLevel(key));
            assertFalse(NativeStructureDimensions.isPlotLevel(key));
        }
    }

    @Test
    void referenceBackendIsPartOfTheRoutingDecision() {
        var id = UUID.randomUUID();
        var host = ResourceLocation.parse("minecraft:overworld");
        assertTrue(SubLevelStructureRefs.isSubLevel(new StructureRef(id, host, ResourceLocation.parse("academy:sublevel"), 1)));
        assertFalse(SubLevelStructureRefs.isSubLevel(new StructureRef(id, host, NativeStructureRuntime.ID, 1)));
        assertFalse(SubLevelStructureRefs.isSubLevel(new StructureRef(id, host, ResourceLocation.parse("other:sublevel"), 1)));
    }

    @Test
    void installationPreflightRetainsEveryKindOfNativeOwnership() {
        var empty = new NativeStructureManifest.Preflight(0, false, true);
        var selected = StructureBackendRouter.decide(true, empty, "tested");
        assertEquals(StructureBackendStatus.Mode.SABLE, selected.mode());
        assertTrue(selected.sableQueriesAvailable());
        for (var existing : new NativeStructureManifest.Preflight[] {
                new NativeStructureManifest.Preflight(2, true, true),
                new NativeStructureManifest.Preflight(0, true, true),
                new NativeStructureManifest.Preflight(0, false, false)}) {
            var result = StructureBackendRouter.decide(true, existing, "retained");
            assertEquals(StructureBackendStatus.Mode.MIGRATION_REQUIRED, result.mode());
            assertEquals(existing.structures(), result.storedNativeStructures());
            assertTrue(result.sableQueriesAvailable());
        }
        var unavailable = StructureBackendRouter.decide(false, empty, "bridge initialization failed");
        assertEquals(StructureBackendStatus.Mode.INCOMPATIBLE, unavailable.mode());
        assertFalse(unavailable.sableQueriesAvailable());
    }
}
