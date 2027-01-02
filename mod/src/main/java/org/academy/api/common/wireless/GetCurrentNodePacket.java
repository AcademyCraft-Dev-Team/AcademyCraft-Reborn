package org.academy.api.common.wireless;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.misaka.api.common.network.packet.ServerboundRequest;

public class GetCurrentNodePacket implements ServerboundRequest<GetCurrentNodePacket.Response> {
    public static final StreamCodec<ByteBuf, GetCurrentNodePacket> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            GetCurrentNodePacket::getUserPos,
            GetCurrentNodePacket::new
    );

    private final BlockPos userPos;

    public GetCurrentNodePacket(BlockPos userPos) {
        this.userPos = userPos;
    }

    public BlockPos getUserPos() {
        return userPos;
    }

    public static class Response {
        public static final StreamCodec<ByteBuf, Response> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                Response::isNone,
                ByteBufCodecs.STRING_UTF8,
                Response::getNodeName,
                Response::new
        );

        private final boolean isNull;
        private final String nodeName;

        public Response(boolean isNull, String nodeName) {
            this.isNull = isNull;
            this.nodeName = nodeName;
        }

        public boolean isNone() {
            return isNull;
        }

        public String getNodeName() {
            return nodeName;
        }
    }
}
