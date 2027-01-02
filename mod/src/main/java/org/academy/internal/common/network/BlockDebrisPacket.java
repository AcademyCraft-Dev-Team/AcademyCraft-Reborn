package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import org.academy.api.common.geometry.MaterialGrid;
import org.misaka.api.common.network.packet.Clientbound;

public final class BlockDebrisPacket implements Clientbound {
    public static final StreamCodec<ByteBuf, BlockDebrisPacket> CODEC = StreamCodec.composite(
            Identifier.STREAM_CODEC, p -> p.dimension, BlockPos.STREAM_CODEC, p -> p.pos,
            ByteBufCodecs.VAR_INT, p -> p.stateId, ByteBufCodecs.fromCodec(MaterialGrid.CODEC, NbtAccounter::defaultQuota), p -> p.grid,
            BlockDebrisPacket::new);
    public final Identifier dimension;
    public final BlockPos pos;
    public final int stateId;
    public final MaterialGrid grid;

    public BlockDebrisPacket(Identifier dimension, BlockPos pos, int stateId, MaterialGrid grid) {
        this.dimension = dimension;
        this.pos = pos.immutable();
        this.stateId = stateId;
        this.grid = grid;
    }
}
