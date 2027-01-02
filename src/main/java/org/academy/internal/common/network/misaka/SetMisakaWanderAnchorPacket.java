package org.academy.internal.common.network.misaka;

import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.ChunkPos;
import org.academy.internal.common.world.entity.misaka.InteractionGate;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.server.misaka.MisakaPanelSupport;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.UUID;

/** Privilege player sets the sister's manual wander anchor to the player's current chunk. */

public final class SetMisakaWanderAnchorPacket
        implements Serverbound {
    public static final StreamCodec<ByteBuf, SetMisakaWanderAnchorPacket> CODEC = StreamCodec.composite(
            MisakaPacketCodecs.UUID_STREAM_CODEC,
            SetMisakaWanderAnchorPacket::entityUuid,
            SetMisakaWanderAnchorPacket::new
    );
    private static boolean serverInitialized;

    private final UUID entityUuid;

    public SetMisakaWanderAnchorPacket(UUID entityUuid) {
        this.entityUuid = entityUuid;
    }

    public UUID entityUuid() {
        return entityUuid;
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
        public static void handle(SetMisakaWanderAnchorPacket packet, ServerReceiveContext received) {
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
            ChunkPos anchor = ChunkPos.containing(session.player().blockPosition());
            MisakaSisterRoster.get(session.level().getServer()).modify(session.record().misakaUuid, sisterRecord ->
                    sisterRecord.wanderAnchorChunk = anchor);
            MisakaPanelSupport.sendPanel(session.player(), session.sister());
        }
    }
}
