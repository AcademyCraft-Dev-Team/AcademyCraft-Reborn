package org.academy.api.common.wireless;

import org.misaka.api.common.network.packet.Serverbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;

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
