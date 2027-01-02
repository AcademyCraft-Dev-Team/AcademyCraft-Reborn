package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.server.misaka.MisakaEquipmentRuntime;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;

public final class MisakaEquipmentActionPacket implements Serverbound {
    public static final StreamCodec<ByteBuf, MisakaEquipmentActionPacket> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, packet -> packet.action, ByteBufCodecs.BOOL, packet -> packet.enabled,
            ByteBufCodecs.FLOAT, packet -> packet.yaw, ByteBufCodecs.FLOAT, packet -> packet.pitch,
            MisakaEquipmentActionPacket::new);
    private static boolean initialized;
    private final int action;
    private final boolean enabled;
    private final float yaw;
    private final float pitch;

    public MisakaEquipmentActionPacket(int action, boolean enabled) {
        this(action, enabled, 0.0f, 0.0f);
    }

    public MisakaEquipmentActionPacket(int action, boolean enabled, float yaw, float pitch) {
        this.action = action;
        this.enabled = enabled;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public static synchronized void initServer() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(MisakaEquipmentActionPacket packet, ServerReceiveContext received) {
            MisakaEquipmentRuntime.action(received.player(), packet.action, packet.enabled,
                    packet.yaw, packet.pitch);
        }
    }
}
