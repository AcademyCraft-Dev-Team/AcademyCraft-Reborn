package org.academy.internal.common.network;

import org.misaka.api.server.network.ServerReceiveContext;
import org.misaka.api.common.network.packet.Serverbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.common.structure.StructureHit;
import org.academy.internal.common.structure.space.NativeStructureMiningSessions;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.Objects;

/** Input intent only; no client duration, progress or replacement block is accepted. */

public final class NativeStructureMinePacket implements Serverbound {
    public enum Action { START, HOLD, STOP, ABORT }

    public static final StreamCodec<ByteBuf, NativeStructureMinePacket> CODEC = new StreamCodec<>() {
        @Override public NativeStructureMinePacket decode(ByteBuf input) {
            var buffer = new FriendlyByteBuf(input);
            int action = buffer.readUnsignedByte();
            if (action >= Action.values().length) throw new IllegalArgumentException("Invalid mining action");
            long requestId = buffer.readLong();
            StructureHit hit = null;
            if (action != Action.ABORT.ordinal()) hit = NativeStructureHitCodec.CODEC.decode(buffer);
            if (buffer.isReadable()) throw new IllegalArgumentException("Unexpected mining payload");
            return new NativeStructureMinePacket(Action.values()[action], requestId, hit);
        }

        @Override public void encode(ByteBuf output, NativeStructureMinePacket packet) {
            output.writeByte(packet.action.ordinal());
            output.writeLong(packet.requestId);
            if (packet.observation != null) NativeStructureHitCodec.CODEC.encode(output, packet.observation);
        }
    };
    private static boolean initialized;
    private final Action action;
    private final long requestId;
    private final @Nullable StructureHit observation;

    public NativeStructureMinePacket(Action action, long requestId, @Nullable StructureHit observation) {
        this.action = Objects.requireNonNull(action, "action");
        if (requestId <= 0 || (action == Action.ABORT) != (observation == null)) {
            throw new IllegalArgumentException("Invalid mining request identity or observation");
        }
        this.requestId = requestId;
        this.observation = observation;
    }

    public Action action() { return action; }
    public long requestId() { return requestId; }
    public @Nullable StructureHit observation() { return observation; }
    /** Compatibility accessor; continuation observations are available through observation(). */
    public @Nullable StructureHit startHit() { return action == Action.START ? observation : null; }

    public static synchronized void initServer() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Server {
        @SubscribePacket public static void handle(NativeStructureMinePacket packet, ServerReceiveContext received) {
            var player = received.player();
            switch (packet.action) {
                case START -> NativeStructureMiningSessions.start(player, packet.requestId, Objects.requireNonNull(packet.observation));
                case HOLD -> NativeStructureMiningSessions.hold(player, packet.requestId, Objects.requireNonNull(packet.observation));
                case STOP -> NativeStructureMiningSessions.stop(player, packet.requestId, Objects.requireNonNull(packet.observation));
                case ABORT -> NativeStructureMiningSessions.abort(player, packet.requestId);
            }
        }
    }
}
