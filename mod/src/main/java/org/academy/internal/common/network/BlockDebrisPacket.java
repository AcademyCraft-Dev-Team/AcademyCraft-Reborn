package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import org.academy.api.common.geometry.MaterialGrid;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

@PacketTarget(ThreadType.CLIENT)
public final class BlockDebrisPacket extends Packet<ClientPacketListener, BlockDebrisPacket> {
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

    @Override public PacketType<ClientPacketListener, BlockDebrisPacket> getPacketType() { return PacketTypes.BLOCK_DEBRIS.get(); }
}
