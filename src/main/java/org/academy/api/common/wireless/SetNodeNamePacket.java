package org.academy.api.common.wireless;

import org.misaka.api.common.network.packet.Serverbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public class SetNodeNamePacket implements Serverbound {
    public static final StreamCodec<ByteBuf, SetNodeNamePacket> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            SetNodeNamePacket::getNodePos,
            ByteBufCodecs.STRING_UTF8,
            SetNodeNamePacket::getNewName,
            SetNodeNamePacket::new
    );

    private final BlockPos nodePos;
    private final String newName;

    public SetNodeNamePacket(BlockPos nodePos, String newName) {
        this.nodePos = nodePos;
        this.newName = newName;
    }

    public BlockPos getNodePos() {
        return nodePos;
    }

    public String getNewName() {
        return newName;
    }
}
