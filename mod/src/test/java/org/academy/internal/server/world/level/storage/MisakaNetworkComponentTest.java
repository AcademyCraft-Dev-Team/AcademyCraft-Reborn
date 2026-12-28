package org.academy.internal.server.world.level.storage;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.academy.internal.server.world.level.storage.MisakaNetworkRegistry.collectNodeComponent;
import static org.junit.jupiter.api.Assertions.*;

class MisakaNetworkComponentTest {
    private static final BlockPos HUB = new BlockPos(-3, 64, -3);
    private static final BlockPos EAST = new BlockPos(3, 64, -3);
    private static final BlockPos SOUTH = new BlockPos(-3, 64, 3);
    private static final BlockPos CORNER = new BlockPos(3, 64, 3);
    private static final Set<BlockPos> ARRAY = Set.of(HUB, EAST, SOUTH, CORNER);

    @Test
    void everyCornerResolvesTheSameExistingIdentityWithoutReversingPowerLinks() {
        var data = new WirelessNetworkData();
        ARRAY.forEach(data::ensureNodeRegistered);
        var registry = new MisakaNetworkRegistry();
        var original = registry.assignComponent(collectNodeComponent(data, HUB));
        for (var leaf : Set.of(EAST, SOUTH, CORNER)) assertTrue(data.connectUserToNode(HUB, leaf));
        var machine = HUB.above();
        assertTrue(data.connectUserToNode(HUB, machine));

        for (var start : ARRAY) {
            assertEquals(ARRAY, collectNodeComponent(data, start));
            assertEquals(original, registry.assignComponent(collectNodeComponent(data, start)));
            if (!start.equals(HUB)) {
                var config = data.getNodeConfig(start);
                assertNotNull(config);
                assertTrue(config.connectedUsers.isEmpty());
            }
        }
        assertEquals(Set.of(machine), collectNodeComponent(data, machine));
        assertEquals(Set.of(original), registry.knownNetworkIds());
        var saved = WirelessNetworkData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
        var reloaded = WirelessNetworkData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(ARRAY, collectNodeComponent(reloaded, CORNER));
    }

    @Test
    void movingAndRemovingAnIntermediateNodeInvalidatesUpstreamLinks() {
        var data = new WirelessNetworkData();
        ARRAY.forEach(data::ensureNodeRegistered);
        assertTrue(data.connectUserToNode(HUB, EAST));
        assertTrue(data.connectUserToNode(EAST, CORNER));
        assertEquals(Set.of(HUB, EAST, CORNER), collectNodeComponent(data, CORNER));
        assertTrue(data.connectUserToNode(SOUTH, EAST));
        assertEquals(Set.of(SOUTH, EAST, CORNER), collectNodeComponent(data, CORNER));
        assertEquals(Set.of(HUB), collectNodeComponent(data, HUB));
        assertTrue(data.disconnectUserFromNode(SOUTH, EAST));
        assertEquals(Set.of(EAST, CORNER), collectNodeComponent(data, CORNER));
        assertTrue(data.disconnectUserFromAllNodes(CORNER));
        assertEquals(Set.of(CORNER), collectNodeComponent(data, CORNER));
    }
}
