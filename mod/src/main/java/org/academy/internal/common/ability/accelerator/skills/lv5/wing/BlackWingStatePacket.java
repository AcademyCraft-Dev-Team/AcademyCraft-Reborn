package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.common.ability.accelerator.Accelerator;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Clientbound;


/**
 * Activation/cancellation and tracking baseline; no periodic animation progress traffic.
 */
public final class BlackWingStatePacket implements Clientbound {
    public static final StreamCodec<ByteBuf, BlackWingStatePacket> CODEC = StreamCodec.of((buf, packet) -> {
        ByteBufCodecs.VAR_INT.encode(buf, packet.entityId);
        buf.writeLong(packet.epoch);
        buf.writeLong(packet.sequenceFloor);
        buf.writeBoolean(packet.active);
    }, buf -> new BlackWingStatePacket(ByteBufCodecs.VAR_INT.decode(buf), buf.readLong(), buf.readLong(), buf.readBoolean()));
    private static boolean initialized;
    private final int entityId;
    private final long epoch, sequenceFloor;
    private final boolean active;

    public BlackWingStatePacket(int entityId, long epoch, long sequenceFloor, boolean active) {
        this.entityId = entityId;
        this.epoch = epoch;
        this.sequenceFloor = sequenceFloor;
        this.active = active;
    }

    public static void initClient() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    public static final class Client {
        private Client() {
        }

        @SubscribePacket
        public static void handle(BlackWingStatePacket packet) {
            Accelerator.Client.WingVfx.syncBlackState(packet.entityId, packet.epoch, packet.sequenceFloor, packet.active);
        }
    }
}
