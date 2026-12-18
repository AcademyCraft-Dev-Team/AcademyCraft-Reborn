package org.academy.internal.common.network.misaka;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.codec.ByteBufCodecs;
import org.academy.internal.server.wireless.EquipmentEnergy;
import org.academy.internal.server.wireless.SatelliteEnergyService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MisakaEquipmentEnergyPacketTest {
    @Test
    void roundTripKeepsPerSlotEnergyAndNetworkSelection() {
        var network = UUID.randomUUID();
        var packet = new MisakaEquipmentEnergyPacket(true, network, "charging", 700, 1000,
                List.of(new SatelliteEnergyService.Network(network, "远征电网", true)),
                List.of(new EquipmentEnergy.StoredEnergy("head", "item.academy.test", 500, 1000),
                        new EquipmentEnergy.StoredEnergy("curios.necklace.0", "item.academy.test", 17, 2000)));
        var buffer = Unpooled.buffer();
        try {
            MisakaEquipmentEnergyPacket.CODEC.encode(buffer, packet);
            var decoded = MisakaEquipmentEnergyPacket.CODEC.decode(buffer);
            assertTrue(decoded.enabled());
            assertEquals(network, decoded.networkId());
            assertEquals(700, decoded.transferred());
            assertEquals(1000, decoded.chargeLimit());
            assertEquals(packet.networks(), decoded.networks());
            assertEquals(packet.equipment(), decoded.equipment());
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsNegativeOrOversizedNetworkListsBeforeAllocation() {
        for (int count : new int[]{-1, MisakaEquipmentEnergyPacket.MAX_ROWS + 1}) {
            var buffer = Unpooled.buffer();
            try {
                buffer.writeBoolean(false);
                buffer.writeBoolean(false);
                ByteBufCodecs.STRING_UTF8.encode(buffer, "disabled");
                ByteBufCodecs.VAR_INT.encode(buffer, 1000);
                ByteBufCodecs.VAR_INT.encode(buffer, 0);
                ByteBufCodecs.VAR_INT.encode(buffer, count);
                assertThrows(DecoderException.class, () -> MisakaEquipmentEnergyPacket.CODEC.decode(buffer));
            } finally {
                buffer.release();
            }
        }
    }
}
