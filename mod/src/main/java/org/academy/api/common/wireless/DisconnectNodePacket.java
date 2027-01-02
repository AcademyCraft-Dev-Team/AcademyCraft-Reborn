package org.academy.api.common.wireless;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import org.misaka.api.common.network.packet.Serverbound;

public class DisconnectNodePacket implements Serverbound {
    public static final StreamCodec<ByteBuf, DisconnectNodePacket> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            DisconnectNodePacket::getUserPos,
            DisconnectNodePacket::new
    );

    private final BlockPos userPos;

    public DisconnectNodePacket(BlockPos userPos) {
        this.userPos = userPos;
    }

    public BlockPos getUserPos() {
        return userPos;
    }
}
