package org.academy.internal.server.world.level.storage;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class MisakaRelayLifecycleTest {
    @Test
    void failedCrashRespawnsRemoveAllMissingSatellitesAndKeepOrbitingOnes() {
        var registry = new MisakaRelayRegistry();
        var networkId = UUID.randomUUID();
        var dimension = MisakaSavedDataCodecs.DEFAULT_OVERWORLD;
        var survivor = new MisakaRelayEntry(UUID.randomUUID(), networkId, dimension, false,
                BlockPos.ZERO, dimension, BlockPos.ZERO, null, MisakaRelayEntry.Phase.ORBIT);
        registry.testingPutOrbit(survivor);
        for (int i = 1; i <= 2; i++) {
            var entry = new MisakaRelayEntry(UUID.randomUUID(), networkId, dimension, false,
                    new BlockPos(i, 0, 0), dimension, BlockPos.ZERO, null, MisakaRelayEntry.Phase.ORBIT);
            registry.testingPutOrbit(entry);
            registry.testingBeginCrashPhaseOnly(entry.satelliteId);
        }

        registry.lifecycle.tryRespawnMissing(null);

        assertEquals(1, registry.all().size());
        assertSame(survivor, registry.get(survivor.satelliteId));
        assertEquals(survivor.satelliteId, registry.laserBoundSatellite(dimension, survivor.laserPos));
    }
}
