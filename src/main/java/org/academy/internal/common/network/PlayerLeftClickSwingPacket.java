package org.academy.internal.common.network;

import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.PlatinumWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.academy.internal.common.ability.mentalout.control.PlayerControlSessionManager;
import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

/** Logical attack-key intent, including attacks with a custom animation or no target. */

public final class PlayerLeftClickSwingPacket
        implements Serverbound {
    public static final PlayerLeftClickSwingPacket INSTANCE = new PlayerLeftClickSwingPacket();
    public static final StreamCodec<ByteBuf, PlayerLeftClickSwingPacket> CODEC =
            StreamCodec.unit(INSTANCE);
    private static boolean serverInitialized;

    private PlayerLeftClickSwingPacket() {
    }

    public static synchronized void initServer() {
        if (serverInitialized) return;
        serverInitialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(PlayerLeftClickSwingPacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (!player.isAlive()
                    || player.isSpectator()
                    || PlayerControlSessionManager.blocksUntrustedWorldAction(player)
                    || MentalControlRuntime.isFrozen(player)) {
                return;
            }
            BlackWing.Server.onLeftClickSwing(player);
            WhiteWing.Server.onLeftClickSwing(player);
            PlatinumWing.Server.onLeftClickSwing(player);
        }
    }
}
