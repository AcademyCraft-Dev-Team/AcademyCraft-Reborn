package org.academy.internal.common.network.misaka;

import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.common.world.entity.misaka.InteractionGate;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.WanderStyle;
import org.academy.internal.server.misaka.MisakaPanelSupport;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.UUID;

public final class SetMisakaWanderStylePacket
        implements Serverbound {
    public static final StreamCodec<ByteBuf, SetMisakaWanderStylePacket> CODEC = StreamCodec.composite(
            MisakaPacketCodecs.UUID_STREAM_CODEC,
            SetMisakaWanderStylePacket::entityUuid,
            ByteBufCodecs.VAR_INT,
            SetMisakaWanderStylePacket::style,
            SetMisakaWanderStylePacket::new
    );
    private static boolean serverInitialized;

    private final UUID entityUuid;
    private final int style;

    public SetMisakaWanderStylePacket(UUID entityUuid, int style) {
        this.entityUuid = entityUuid;
        this.style = style;
    }

    public UUID entityUuid() {
        return entityUuid;
    }

    public int style() {
        return style;
    }

    public static synchronized void initServer() {
        if (serverInitialized) {
            return;
        }
        serverInitialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(SetMisakaWanderStylePacket packet, ServerReceiveContext received) {
            var session = MisakaPanelSupport.load(received.player(), packet.entityUuid());
            if (session == null) {
                return;
            }
            if (!session.allow(InteractionGate.Intent.STATE)) {
                return;
            }
            session.touch();
            if (!session.inRange(MisakaSisterEntity.PANEL_RANGE_SQR)) {
                return;
            }
            var wanderStyle = WanderStyle.fromOrdinal(packet.style());
            MisakaSisterRoster.get(session.level().getServer()).modify(session.record().misakaUuid, sisterRecord ->
                    sisterRecord.wanderStyle = wanderStyle);
            session.sister().setWanderStyle(wanderStyle);
        }
    }
}
