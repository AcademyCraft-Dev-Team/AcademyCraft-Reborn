package org.misaka.api.common.network.future.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public record FutureResponsePacket(int futureId, int targetPacketTypeId, byte[] bytes) implements FuturePacket {
    public static final StreamCodec<ByteBuf, FutureResponsePacket> CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, FutureResponsePacket::futureId,
            ByteBufCodecs.INT, FutureResponsePacket::targetPacketTypeId,
            ByteBufCodecs.BYTE_ARRAY, FutureResponsePacket::bytes,
            FutureResponsePacket::new
    );
}
