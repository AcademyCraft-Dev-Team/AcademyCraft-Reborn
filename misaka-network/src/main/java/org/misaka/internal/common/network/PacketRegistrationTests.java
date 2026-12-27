package org.misaka.internal.common.network;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.game.GameProtocols;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.misaka.MisakaNetwork;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.common.network.packet.C2SPacket;
import org.misaka.api.common.network.packet.S2CPacket;

import java.util.ArrayList;
import java.util.Collections;

@GameTestHolder(MisakaNetwork.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PacketRegistrationTests {
    @GameTest(template = "empty")
    public static void misakaPacketRegistration(GameTestHelper helper) {
        var serverbound = new ArrayList<PacketType<?>>();
        var clientbound = new ArrayList<PacketType<?>>();
        GameProtocols.SERVERBOUND_TEMPLATE.listPackets((type, id) -> serverbound.add(type));
        GameProtocols.CLIENTBOUND_TEMPLATE.listPackets((type, id) -> clientbound.add(type));
        helper.assertTrue(Collections.frequency(serverbound, C2SPacket.TYPE) == 1
                && serverbound.getLast() == C2SPacket.TYPE, "Invalid serverbound play packet registration");
        helper.assertTrue(Collections.frequency(clientbound, S2CPacket.TYPE) == 1
                && clientbound.getLast() == S2CPacket.TYPE, "Invalid clientbound play packet registration");
        for (var holder : PacketTypes.PACKET_TYPES.getEntries()) {
            var type = holder.get();
            helper.assertTrue(NetworkSystem.getPacketTypeById(type.getPacketId()) == type,
                    "Invalid packet registry id for " + holder.getId());
        }
        helper.succeed();
    }
}
