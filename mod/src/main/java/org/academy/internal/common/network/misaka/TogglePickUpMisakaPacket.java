package org.academy.internal.common.network.misaka;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.world.entity.misaka.InteractionGate;
import org.academy.internal.common.world.entity.misaka.MisakaInteractionFeedback;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.server.misaka.MisakaPanelSupport;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;

import java.util.UUID;

public final class TogglePickUpMisakaPacket
        implements Serverbound {
    public static final StreamCodec<ByteBuf, TogglePickUpMisakaPacket> CODEC = StreamCodec.composite(
            MisakaPacketCodecs.UUID_STREAM_CODEC,
            TogglePickUpMisakaPacket::entityUuid,
            TogglePickUpMisakaPacket::new
    );
    private static boolean serverInitialized;

    private final UUID entityUuid;

    public TogglePickUpMisakaPacket(UUID entityUuid) {
        this.entityUuid = entityUuid;
    }

    public static synchronized void initServer() {
        if (serverInitialized) {
            return;
        }
        serverInitialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public UUID entityUuid() {
        return entityUuid;
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(TogglePickUpMisakaPacket packet, ServerReceiveContext received) {
            var player = received.player();

            for (var passenger : player.getPassengers()) {
                if (passenger instanceof MisakaSisterEntity sister && sister.getUUID().equals(packet.entityUuid())) {
                    release(player, sister);
                    return;
                }
            }
            var session = MisakaPanelSupport.load(player, packet.entityUuid());
            if (session == null || !session.player().isAlive()) {
                return;
            }
            if (!session.inRange(MisakaSisterEntity.PICKUP_RANGE_SQR)) {
                return;
            }
            if (!session.allow(InteractionGate.Intent.PICKUP)) {
                MisakaInteractionFeedback.pickupDenied(session.player());
                return;
            }
            session.touch();
            MisakaSisterRoster.get(session.level().getServer()).setDirty();
            if (!session.sister().startRiding(player, true, true)) {
                MisakaInteractionFeedback.pickupDenied(player);
                return;
            }
            syncPassengers(player);
        }

        public static void release(ServerPlayer player, MisakaSisterEntity sister) {
            if (sister.getVehicle() != player) return;
            sister.stopRiding();
            syncPassengers(player);
        }

        private static void syncPassengers(ServerPlayer player) {
            var packet = new ClientboundSetPassengersPacket(player);

            if (ServerPlayerUtil.isOnline(player)) player.connection.send(packet);
            var level = player.level();
            for (ServerPlayer viewer : level.players()) {
                if (!ServerPlayerUtil.isOnline(viewer)) continue;
                if (viewer != player && viewer.distanceToSqr(player) <= 64.0 * 64.0) {
                    viewer.connection.send(packet);
                }
            }
        }
    }
}
