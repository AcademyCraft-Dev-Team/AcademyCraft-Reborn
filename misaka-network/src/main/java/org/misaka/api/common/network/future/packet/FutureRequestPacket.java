package org.misaka.api.common.network.future.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public record FutureRequestPacket(int futureId, int targetPacketTypeId, byte[] bytes) implements FuturePacket {
    public static final StreamCodec<ByteBuf, FutureRequestPacket> CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, FutureRequestPacket::futureId,
            ByteBufCodecs.INT, FutureRequestPacket::targetPacketTypeId,
            ByteBufCodecs.BYTE_ARRAY, FutureRequestPacket::bytes,
            FutureRequestPacket::new
    );
}
