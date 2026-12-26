package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.server.misaka.MisakaEquipmentRuntime;
import org.jspecify.annotations.NonNull;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

@PacketTarget(ThreadType.SERVER)
public final class MisakaEquipmentActionPacket extends Packet<ServerGamePacketListenerImpl, MisakaEquipmentActionPacket> {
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

    @Override
    public @NonNull PacketType<ServerGamePacketListenerImpl, MisakaEquipmentActionPacket> getPacketType() {
        return PacketTypes.MISAKA_EQUIPMENT_ACTION.get();
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(MisakaEquipmentActionPacket packet) {
            MisakaEquipmentRuntime.action(packet.getPacketListener().getPlayer(), packet.action, packet.enabled,
                    packet.yaw, packet.pitch);
        }
    }
}
