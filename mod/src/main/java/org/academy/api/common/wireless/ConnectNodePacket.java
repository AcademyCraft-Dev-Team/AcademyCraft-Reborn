package org.academy.api.common.wireless;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.misaka.api.common.network.packet.Serverbound;

public class ConnectNodePacket implements Serverbound {
    public static final StreamCodec<ByteBuf, ConnectNodePacket> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            ConnectNodePacket::getUserPos,
            ByteBufCodecs.STRING_UTF8,
            ConnectNodePacket::getTargetNodeName,
            ByteBufCodecs.STRING_UTF8,
            ConnectNodePacket::getPasswordAttempt,
            ConnectNodePacket::new
    );

    private final BlockPos userPos;
    private final String targetNodeName;
    private final String passwordAttempt;

    public ConnectNodePacket(BlockPos userPos, String targetNodeName, String passwordAttempt) {
        this.userPos = userPos;
        this.targetNodeName = targetNodeName;
        this.passwordAttempt = passwordAttempt;
    }

    public BlockPos getUserPos() {
        return userPos;
    }

    public String getTargetNodeName() {
        return targetNodeName;
    }

    public String getPasswordAttempt() {
        return passwordAttempt;
    }
}
