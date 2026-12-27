package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.academy.internal.common.sublevel.SubLevelId;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;
import java.util.Objects;
import java.util.Set;

@PacketTarget(ThreadType.CLIENT)
public final class SubLevelChestLidsPacket extends Packet<ClientPacketListener, SubLevelChestLidsPacket> {
    private static final StreamCodec<ByteBuf, Set<BlockPos>> POSITIONS = BlockPos.STREAM_CODEC
            .apply(ByteBufCodecs.list(NativeStructureView.MAX_CELLS)).map(Set::copyOf, List::copyOf);
    public static final StreamCodec<ByteBuf, SubLevelChestLidsPacket> CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, packet -> packet.dimension,
            UUIDUtil.STREAM_CODEC.map(SubLevelId::new, SubLevelId::value), packet -> packet.id,
            POSITIONS, packet -> packet.openPositions, SubLevelChestLidsPacket::new);

    public final ResourceLocation dimension;
    public final SubLevelId id;
    public final Set<BlockPos> openPositions;

    SubLevelChestLidsPacket(ResourceLocation dimension, SubLevelId id, Set<BlockPos> openPositions) {
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.id = Objects.requireNonNull(id, "id");
        this.openPositions = Set.copyOf(openPositions);
    }

    public static void send(ServerPlayer recipient, SubLevelId id, Set<BlockPos> openPositions) {
        MisakaNetworkServer.send(recipient, new SubLevelChestLidsPacket(
                recipient.serverLevel().dimension().location(), id, openPositions));
    }

    @Override
    public PacketType<ClientPacketListener, SubLevelChestLidsPacket> getPacketType() {
        return PacketTypes.SUBLEVEL_CHEST_LIDS.get();
    }
}
