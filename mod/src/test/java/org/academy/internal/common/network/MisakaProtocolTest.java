package org.academy.internal.common.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.client.sync.ClientSyncManager;
import org.academy.api.common.sync.DataType;
import org.academy.api.common.sync.SyncField;
import org.academy.api.common.sync.SyncKey;
import org.academy.api.common.sync.packet.SyncDataPacket;
import org.academy.api.common.wireless.GetCurrentNodePacket;
import org.junit.jupiter.api.Test;
import org.misaka.api.common.network.future.packet.FutureRequestPacket;
import org.misaka.api.common.network.future.packet.FutureResponsePacket;
import org.misaka.api.common.network.packet.PacketBytes;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MisakaProtocolTest {
    @Test
    void preservesNodeQueryAndExecutionAcknowledgementWireSamples() {
        var hex = HexFormat.of();
        var request = new GetCurrentNodePacket(new BlockPos(-4, 70, 123));
        var response = new GetCurrentNodePacket.Response(false, "misaka-甲");
        var outbound = new FutureRequestPacket(456, 123, PacketBytes.encode(GetCurrentNodePacket.CODEC, request));
        var inbound = new FutureResponsePacket(456, 124, PacketBytes.encode(GetCurrentNodePacket.Response.CODEC, response));
        assertEquals("000001c80000007b08ffffff000007b046", hex.formatHex(PacketBytes.encode(FutureRequestPacket.CODEC, outbound)));
        assertEquals("000001c80000007c0c000a6d6973616b612de794b2", hex.formatHex(PacketBytes.encode(FutureResponsePacket.CODEC, inbound)));
        var ack = new EntityExecutionAckPacket(new UUID(1, 2), new UUID(-3, 4), true);
        assertEquals("00000000000000010000000000000002fffffffffffffffd000000000000000401",
                hex.formatHex(PacketBytes.encode(EntityExecutionAckPacket.CODEC, ack)));
    }

    @Test
    void ignoresMismatchedSyncTypeAndRejectsOverwritingTheReceiver() {
        var key = new SyncKey(ResourceLocation.fromNamespaceAndPath("test", "charging"));
        var field = new SyncField<>(key, new DataType<>(Boolean.class, ByteBufCodecs.BOOL));
        var wrong = new SyncField<>(key, new DataType<>(Integer.class, ByteBufCodecs.INT));
        var values = new ArrayList<Boolean>();
        ClientSyncManager.register(field, values::add);
        assertThrows(IllegalStateException.class, () -> ClientSyncManager.register(wrong, unused -> fail()));
        ClientSyncManager.onSync(SyncDataPacket.of(wrong, 1));
        ClientSyncManager.onSync(SyncDataPacket.of(field, true));
        assertEquals(List.of(true), values);
    }
}
