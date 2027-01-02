package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import org.misaka.api.common.network.packet.Clientbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.client.render.vfx.WhiteWingVfxClient;
import org.academy.internal.client.render.vfx.WingVfx;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

public final class AdvancedWingTransitionPacket implements Clientbound {
    public static final StreamCodec<ByteBuf, AdvancedWingTransitionPacket> CODEC = StreamCodec.of(
            (buf, packet) -> ByteBufCodecs.VAR_INT.encode(buf, packet.entityId),
            buf -> new AdvancedWingTransitionPacket(ByteBufCodecs.VAR_INT.decode(buf))
    );
    private static boolean clientInitialized;
    private final int entityId;

    public AdvancedWingTransitionPacket(int entityId) {
        this.entityId = entityId;
    }

    public static void initClient() {
        if (clientInitialized) return;
        clientInitialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    public static final class Client {
        private Client() {
        }

        @SubscribePacket
        public static void handleTransition(AdvancedWingTransitionPacket packet) {
            WingVfx.enqueueBlackToWhiteTransition(packet.entityId);
            WhiteWingVfxClient.transition(packet.entityId);
        }
    }
}
