package org.academy.addon.server.ability;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DarkmatterEntanglementDataTest {
    private static final UUID OWNER = new UUID(0, 11);
    private static final UUID OTHER = new UUID(0, 22);
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID LOCAL = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);

    @Test
    void settlementIsAtomicAndLocalFirstAfterReload() {
        var data = new DarkmatterEntanglementData();
        data.setFrequency(OWNER, 8);
        data.connect(OWNER, THIRD, 8);
        data.connect(OWNER, LOCAL, 9);
        data.connect(OWNER, FIRST, 8);
        data.update(OWNER, LOCAL, 2, 4, 7, 10, 10);
        data.update(OWNER, FIRST, 3, 3, 6, 10, 10);
        data.update(OWNER, THIRD, 8, 8, 5, 10, 10);
        var encoded = DarkmatterEntanglementData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
        var loaded = DarkmatterEntanglementData.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(new DarkmatterEntanglementData.Balance(11, 11, 11), loaded.read(OWNER));
        assertFalse(loaded.settle(OWNER, LOCAL, 4, 5, false, missing -> false));
        assertTrue(loaded.settle(OWNER, LOCAL, 4, 5, false,
                missing -> missing.cp() == 0 && missing.mp() == 0));
        assertFalse(loaded.collect(OWNER, LOCAL, 10, 10, amount -> true));
        assertTrue(loaded.collect(OWNER, FIRST, 10, 10, amount -> {
            assertEquals(new DarkmatterEntanglementData.Balance(1, 2, 0), amount);
            return true;
        }));
        assertEquals(new DarkmatterEntanglementData.Balance(8, 8, 11), loaded.read(OWNER));
    }

    @Test
    void ownerIsolationAndReentrantSettlementPreserveBalances() {
        var data = new DarkmatterEntanglementData();
        data.connect(OWNER, FIRST, 0);
        data.connect(OTHER, THIRD, 0);
        data.update(OWNER, FIRST, 2, 4, 6, 10, 10);
        data.update(OTHER, THIRD, 8, 8, 8, 10, 10);
        assertFalse(data.connect(OTHER, FIRST, 0));
        assertFalse(data.collect(OTHER, FIRST, 10, 10, amount -> true));
        assertTrue(data.settle(OWNER, FIRST, 2, 1, true, missing -> {
            assertFalse(data.collect(OWNER, FIRST, 5, 5, amount -> true));
            return missing.cp() == 0 && missing.mp() == 0;
        }));
        assertEquals(new DarkmatterEntanglementData.Balance(0, 3, 6), data.read(OWNER));
        assertEquals(new DarkmatterEntanglementData.Balance(8, 8, 8), data.read(OTHER));
    }

    @Test
    void unloadedLocationRetainsItsDimensionAndOwnerAfterReload() {
        var overworld = new DarkmatterEntanglementData.Location(ResourceLocation.parse("minecraft:overworld"), BlockPos.ZERO);
        var nether = new DarkmatterEntanglementData.Location(ResourceLocation.parse("minecraft:the_nether"), BlockPos.ZERO);
        var data = new DarkmatterEntanglementData();
        data.connect(OWNER, FIRST, 0, overworld);
        data.connect(OWNER, THIRD, 0, nether);
        data.update(OWNER, THIRD, 4, 2, 0, 10, 10);
        var reloaded = DarkmatterEntanglementData.CODEC.parse(JsonOps.INSTANCE,
                DarkmatterEntanglementData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow()).getOrThrow();
        assertEquals(FIRST, reloaded.find(OWNER, overworld));
        assertEquals(THIRD, reloaded.find(OWNER, nether));
        assertNull(reloaded.find(OTHER, nether));
        assertTrue(reloaded.collect(OWNER, Objects.requireNonNull(reloaded.find(OWNER, nether)), 4, 2,
                balance -> balance.cp() == 4 && balance.mp() == 2));
        assertEquals(new DarkmatterEntanglementData.Balance(0, 0, 0), reloaded.read(OWNER));
    }
}
