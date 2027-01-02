package org.misaka.api.common.network.future.packet;

public sealed interface FuturePacket permits FutureRequestPacket, FutureResponsePacket {
    int futureId();
    int targetPacketTypeId();
    byte[] bytes();
}
