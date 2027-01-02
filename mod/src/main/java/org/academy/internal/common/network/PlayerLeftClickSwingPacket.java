package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.server.ability.ServerAddonHooks;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.PlatinumWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;

public final class PlayerLeftClickSwingPacket
        implements Serverbound {
    public static final PlayerLeftClickSwingPacket INSTANCE = new PlayerLeftClickSwingPacket();
    public static final StreamCodec<ByteBuf, PlayerLeftClickSwingPacket> CODEC =
            StreamCodec.unit(INSTANCE);
    private static boolean serverInitialized;

    private PlayerLeftClickSwingPacket() {
    }

    public static void initServer() {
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
                    || ServerAddonHooks.blocksPlayerWorldAction(player)
                    || AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(player) > 0) {
                return;
            }
            BlackWing.Server.onLeftClickSwing(player);
            WhiteWing.Server.onLeftClickSwing(player);
            PlatinumWing.Server.onLeftClickSwing(player);
        }
    }
}
