package org.academy.internal.common.structure;

import org.academy.api.common.structure.StructureBackendStatus;
import org.academy.internal.common.structure.space.NativeStructureManifest;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class StructureBackendRouterTest {
    @Test void installationPreflightRetainsEveryKindOfNativeOwnership() {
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

    @Test void maintainedForkRoutingDoesNotReadArtifactVersionsOrHashes() throws Exception {
        try (var input = StructureBackendRouterTest.class.getResourceAsStream("StructureBackendRouter.class")) {
            assertNotNull(input);
            var pool = new String(input.readAllBytes(), StandardCharsets.ISO_8859_1);
            assertFalse(pool.contains("getVersion"));
            assertFalse(pool.contains("getFilePath"));
            assertFalse(pool.contains("java/security/MessageDigest"));
            assertFalse(pool.contains("capture_and_materialization_unavailable"));
            assertFalse(pool.contains("org/academy/internal/common/structure/sable/"));
            assertFalse(pool.contains("dev/ryanhcode/sable/"));
        }
        try (var input = StructureBackendRouterTest.class.getClassLoader()
                .getResourceAsStream("org/academy/mixin/plugin/MixinPlugin.class")) {
            assertNotNull(input);
            var pool = new String(input.readAllBytes(), StandardCharsets.ISO_8859_1);
            assertFalse(pool.contains("MixinSable"));
            assertFalse(pool.contains("SableContainerMixinGate"));
            assertFalse(pool.contains("SableStaffMixinGate"));
        }
    }
}
