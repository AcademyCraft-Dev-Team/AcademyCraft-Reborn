package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.server.misaka.MisakaDeviceOwnership;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.Objects;

public final class TransferDeviceOwnerPacket
        implements Serverbound {
    public static final StreamCodec<ByteBuf, TransferDeviceOwnerPacket> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            TransferDeviceOwnerPacket::devicePos,
            ByteBufCodecs.STRING_UTF8,
            TransferDeviceOwnerPacket::targetPlayerName,
            TransferDeviceOwnerPacket::new
    );
    private static boolean serverInitialized;

    private final BlockPos devicePos;
    private final String targetPlayerName;

    public TransferDeviceOwnerPacket(@Nullable BlockPos devicePos, @Nullable String targetPlayerName) {
        this.devicePos = devicePos == null ? BlockPos.ZERO : devicePos.immutable();
        this.targetPlayerName = Objects.toString(targetPlayerName, "");
    }

    public static synchronized void initServer() {
        if (serverInitialized) {
            return;
        }
        serverInitialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public BlockPos devicePos() {
        return devicePos;
    }

    public String targetPlayerName() {
        return targetPlayerName;
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(TransferDeviceOwnerPacket packet, ServerReceiveContext received) {
            var player = received.player();
            var level = player.serverLevel();
            var result = MisakaDeviceOwnership.transfer(
                    level,
                    packet.devicePos(),
                    player,
                    packet.targetPlayerName()
            );
            player.sendSystemMessage(
                    Component.translatable(
                            MisakaDeviceOwnership.feedbackKey(result),
                            packet.targetPlayerName()
                    )
            );
        }
    }
}
