package org.academy.internal.server.world.level.storage;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MisakaEquipmentChargingDataTest {
    @Test
    void oldWorldsStartWithChargingDisabled() {
        var data = MisakaEquipmentChargingData.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{}"))
                .getOrThrow();
        var settings = data.settings(UUID.randomUUID());
        assertFalse(settings.enabled());
        assertTrue(settings.networkId().isEmpty());
    }

    @Test
    void persistsIndependentPlayerChoicesAndExplicitDisable() {
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var network = UUID.randomUUID();
        var data = new MisakaEquipmentChargingData();
        data.configure(first, network, true);
        data.configure(second, network, false);
        var encoded = MisakaEquipmentChargingData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
        var loaded = MisakaEquipmentChargingData.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertTrue(loaded.settings(first).enabled());
        assertEquals(network, loaded.settings(first).networkId().orElseThrow());
        assertFalse(loaded.settings(second).enabled());
        assertEquals(network, loaded.settings(second).networkId().orElseThrow());
        loaded.configure(first, null, false);
        assertEquals(MisakaEquipmentChargingData.Settings.DEFAULT, loaded.settings(first));
    }
}
