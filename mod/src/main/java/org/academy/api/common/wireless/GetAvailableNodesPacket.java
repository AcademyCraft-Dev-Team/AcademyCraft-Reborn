package org.academy.api.common.wireless;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.misaka.api.common.network.packet.ServerboundRequest;

import java.util.List;

public class GetAvailableNodesPacket implements ServerboundRequest<GetAvailableNodesPacket.Response> {
    public static final StreamCodec<ByteBuf, GetAvailableNodesPacket> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            GetAvailableNodesPacket::getRequesterPos,
            GetAvailableNodesPacket::new
    );

    private final BlockPos requesterPos;

    public GetAvailableNodesPacket(BlockPos requesterPos) {
        this.requesterPos = requesterPos;
    }

    public BlockPos getRequesterPos() {
        return requesterPos;
    }

    public static class Response {
        public static final StreamCodec<ByteBuf, Response> CODEC = ByteBufCodecs.STRING_UTF8
                .apply(ByteBufCodecs.list())
                .map(Response::new, Response::getAvailableNodeNames);

        private final List<String> availableNodeNames;

        public Response(List<String> availableNodeNames) {
            this.availableNodeNames = availableNodeNames;
        }

        public List<String> getAvailableNodeNames() {
            return availableNodeNames;
        }
    }
}
