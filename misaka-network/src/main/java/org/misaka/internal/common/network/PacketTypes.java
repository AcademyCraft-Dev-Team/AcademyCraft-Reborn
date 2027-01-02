package org.misaka.internal.common.network;

import net.neoforged.neoforge.registries.DeferredRegister;
import org.misaka.MisakaNetwork;
import org.misaka.api.common.network.future.packet.FutureRequestPacket;
import org.misaka.api.common.network.future.packet.FutureResponsePacket;
import org.misaka.api.common.network.packet.PacketType;
import org.misaka.api.common.registries.MisakaNetworkRegistries;

public final class PacketTypes {
    public static final DeferredRegister<PacketType<?>> PACKET_TYPES =
            DeferredRegister.create(MisakaNetworkRegistries.Keys.PACKET_TYPES, MisakaNetwork.MOD_ID);

    static {
        PACKET_TYPES.register("future_request", () -> PacketType.envelope(FutureRequestPacket.class, () -> FutureRequestPacket.CODEC));
        PACKET_TYPES.register("future_response", () -> PacketType.envelope(FutureResponsePacket.class, () -> FutureResponsePacket.CODEC));
    }

    private PacketTypes() {}
}
