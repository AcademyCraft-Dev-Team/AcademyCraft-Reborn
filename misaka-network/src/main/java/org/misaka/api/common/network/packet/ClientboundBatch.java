package org.misaka.api.common.network.packet;

import io.netty.handler.codec.DecoderException;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import org.misaka.MisakaNetwork;
import org.misaka.api.common.network.PlayChannel;

import java.util.List;

public final class ClientboundBatch {
    static final int MAX_COUNT = 64;
    static final int MAX_BYTES = 256 * 1024;
    static final StreamCodec<FriendlyByteBuf, ClientboundBatch> CODEC =
            StreamCodec.of(ClientboundBatch::write, ClientboundBatch::read);
    public static final PlayChannel.Clientbound<ClientboundBatch> CHANNEL =
            new PlayChannel.Clientbound<>(MisakaNetwork.location("batch"), "1", CODEC, true);
    private final S2CPacket[] packets;

    private ClientboundBatch(S2CPacket[] packets) {
        this.packets = packets;
    }

    public static void send(ServerPlayer player, List<S2CPacket> packets) {
        if (packets.isEmpty()) return;
        if (packets.size() == 1 || !CHANNEL.supportedBy(player)) {
            for (var packet : packets) player.connection.send(packet);
            return;
        }
        for (int start = 0; start < packets.size();) {
            int end = nextEnd(packets, start);
            if (end == start + 1) player.connection.send(packets.get(start));
            else CHANNEL.send(player, new ClientboundBatch(packets.subList(start, end).toArray(S2CPacket[]::new)));
            start = end;
        }
    }

    static int nextEnd(List<S2CPacket> packets, int start) {
        int end = start;
        int remaining = MAX_BYTES - 1;
        while (end < packets.size() && end - start < MAX_COUNT) {
            int size = packets.get(end).encodedSize();
            if (size > remaining - VarInt.getByteSize(size)) break;
            remaining -= size + VarInt.getByteSize(size);
            end++;
        }
        return Math.max(start + 1, end);
    }

    private static void write(FriendlyByteBuf output, ClientboundBatch batch) {
        output.writeVarInt(batch.packets.length);
        for (var packet : batch.packets) {
            output.writeVarInt(packet.encodedSize());
            packet.write(output);
        }
    }

    private static ClientboundBatch read(FriendlyByteBuf input) {
        if (input.readableBytes() > MAX_BYTES) throw new DecoderException("Batch too large");
        int count = input.readVarInt();
        if (count < 2 || count > MAX_COUNT) throw new DecoderException("Invalid batch count");
        var packets = new S2CPacket[count];
        for (int i = 0; i < count; i++) {
            int size = input.readVarInt();
            if (size < 1 || size > input.readableBytes()) throw new DecoderException("Invalid frame size");
            packets[i] = new S2CPacket(input.readSlice(size));
        }
        if (input.isReadable()) throw new DecoderException("Trailing batch bytes");
        return new ClientboundBatch(packets);
    }

    public void handle(ClientPacketListener listener) {
        for (var packet : packets) packet.handle(listener);
    }
}
