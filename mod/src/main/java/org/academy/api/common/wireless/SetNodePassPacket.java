package org.academy.api.common.wireless;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.misaka.api.common.network.packet.Serverbound;

public class SetNodePassPacket implements Serverbound {
    public static final StreamCodec<ByteBuf, SetNodePassPacket> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            SetNodePassPacket::getNodePos,
            ByteBufCodecs.STRING_UTF8,
            SetNodePassPacket::getNewPass,
            SetNodePassPacket::new
    );

    private final BlockPos nodePos;
    private final String newPass;

    public SetNodePassPacket(BlockPos nodePos, String newPass) {
        this.nodePos = nodePos;
        this.newPass = newPass;
    }

    public BlockPos getNodePos() {
        return nodePos;
    }

    public String getNewPass() {
        return newPass;
    }
}
