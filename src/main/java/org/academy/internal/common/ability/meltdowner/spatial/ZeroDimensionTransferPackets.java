package org.academy.internal.common.ability.meltdowner.spatial;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.internal.common.network.PacketTypes;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.Objects;
import java.util.UUID;

public final class ZeroDimensionTransferPackets {
    private ZeroDimensionTransferPackets() {}
    public enum Action { OPEN, SYNC, SAVE, PREPARE, COMMIT, RELEASE, CANCEL, SELECT, RECORD_CURRENT, RECORD_AIM,
        CORNER_FIRST, CORNER_SECOND, CLEAR_CORNERS, SAVE_MARK, LOAD_MARK, DELETE_MARK, CONSENT }

    public record Command(Action action, ZeroDimensionTransferData.@Nullable Settings settings, String argument,
                          int slot, @Nullable UUID operation, @Nullable UUID target) {
        public Command {
            Objects.requireNonNull(action);
            Objects.requireNonNull(argument);
            if (argument.length() > 64 || slot < -1 || slot > 7) throw new IllegalArgumentException("Invalid migration command");
        }
        public static Command action(Action action) { return new Command(action, null, "", -1, null, null); }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class Request extends Packet<ServerGamePacketListenerImpl, Request> {
        public static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.of(
                (buffer, packet) -> new FriendlyByteBuf(buffer).writeUtf(ZeroDimensionTransferData.JSON.toJson(packet.command), 8192),
                buffer -> new Request(ZeroDimensionTransferData.JSON.fromJson(new FriendlyByteBuf(buffer).readUtf(8192), Command.class)));
        public final Command command;
        public Request(Command command) { this.command = Objects.requireNonNull(command); }
        @Override public @NonNull PacketType<ServerGamePacketListenerImpl, Request> getPacketType() { return PacketTypes.ZERO_DIMENSION_TRANSFER_REQUEST.get(); }
    }

    @PacketTarget(ThreadType.CLIENT)
    public static final class Response extends Packet<ClientPacketListener, Response> {
        public static final StreamCodec<ByteBuf, Response> CODEC = StreamCodec.of(
                (buffer, packet) -> new FriendlyByteBuf(buffer).writeUtf(ZeroDimensionTransferData.JSON.toJson(packet.state), 131072),
                buffer -> new Response(ZeroDimensionTransferData.JSON.fromJson(new FriendlyByteBuf(buffer).readUtf(131072), ZeroDimensionTransferData.State.class)));
        public final ZeroDimensionTransferData.State state;
        public Response(ZeroDimensionTransferData.State state) { this.state = Objects.requireNonNull(state); }
        @Override public @NonNull PacketType<ClientPacketListener, Response> getPacketType() { return PacketTypes.ZERO_DIMENSION_TRANSFER_RESPONSE.get(); }
    }
}
