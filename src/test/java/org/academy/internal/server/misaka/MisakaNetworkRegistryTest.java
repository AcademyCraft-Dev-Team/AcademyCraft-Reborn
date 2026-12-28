package org.academy.internal.server.misaka;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import org.academy.internal.server.world.level.storage.MisakaNetworkRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MisakaNetworkRegistryTest {
    @AfterEach
    void clear() {
        MisakaNetworkRegistry.testingInstall(null);
    }

    @Test
    void mergeInheritsUuidOfLargerSide() {
        var registry = new MisakaNetworkRegistry();
        MisakaNetworkRegistry.testingInstall(registry);

        var a = new BlockPos(0, 64, 0);
        var b = new BlockPos(1, 64, 0);
        var c = new BlockPos(2, 64, 0);

        UUID large = registry.assignComponent(Set.of(a, b));
        UUID small = UUID.randomUUID();
        registry.testingBind(c, small);

        UUID merged = registry.assignComponent(Set.of(a, b, c));
        assertEquals(large, merged);
        assertEquals(large, registry.get(a).orElseThrow());
        assertEquals(large, registry.get(b).orElseThrow());
        assertEquals(large, registry.get(c).orElseThrow());
    }

    @Test
    void splitLargerFragmentKeepsUuidSmallerGetsNew() {
        var registry = new MisakaNetworkRegistry();
        MisakaNetworkRegistry.testingInstall(registry);

        var a = new BlockPos(0, 0, 0);
        var b = new BlockPos(1, 0, 0);
        var c = new BlockPos(10, 0, 0);
        UUID shared = registry.assignComponent(Set.of(a, b, c));
        assertTrue(registry.rename(shared, "主基地"));

        UUID left = registry.assignComponent(Set.of(a, b));
        UUID right = registry.assignComponent(Set.of(c));

        assertEquals(shared, left);
        assertEquals("主基地", registry.name(left));
        assertEquals("", registry.name(right));
        assertNotEquals(shared, right);
        assertEquals(shared, registry.get(a).orElseThrow());
        assertEquals(right, registry.get(c).orElseThrow());
    }

    @Test
    void namesRoundTripIndependentlyAndLegacyNetworksDefaultToUnnamed() {
        var registry = new MisakaNetworkRegistry();
        var first = registry.assignComponent(Set.of(BlockPos.ZERO));
        var second = registry.assignComponent(Set.of(BlockPos.ZERO.above()));
        var ops = JsonOps.INSTANCE;
        var codec = MisakaNetworkRegistry.CODEC;
        var legacy = codec.encodeStart(ops, registry).getOrThrow();
        assertEquals("", codec.parse(ops, legacy).getOrThrow().name(first));
        assertTrue(registry.rename(first, "  第七学区  "));
        assertTrue(registry.rename(second, "第七学区"));
        var loaded = codec.parse(ops, codec.encodeStart(ops, registry).getOrThrow()).getOrThrow();
        assertFalse(loaded.rename(first, "x".repeat(25)));
        assertFalse(loaded.rename(first, "a\nb"));
        assertFalse(loaded.rename(first, "§cRed"));
        assertFalse(loaded.rename(first, "\u202eabc"));
        assertFalse(loaded.rename(UUID.randomUUID(), "new"));
        assertEquals("第七学区", loaded.name(first));
        assertTrue(loaded.rename(first, "  "));
        assertEquals("", loaded.name(first));
        assertEquals("第七学区", loaded.name(second));
    }

    @Test
    void freshComponentCreatesNewUuid() {
        var registry = new MisakaNetworkRegistry();
        UUID first = registry.assignComponent(Set.of(new BlockPos(5, 5, 5)));
        UUID second = registry.assignComponent(Set.of(new BlockPos(9, 9, 9)));
        assertNotEquals(first, second);
    }
}
