package org.misaka.api.common.network.listener;

@FunctionalInterface
public interface PacketHandler {
    void handlePacket(Object packet, Object context) throws Throwable;
}
