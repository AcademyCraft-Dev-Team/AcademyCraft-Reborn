package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.network.AcademyStreamCodecs;
import org.misaka.api.common.network.packet.Clientbound;
import java.util.List;

public final class BeamMeltPacket implements Clientbound {
    public static final int OPENED_CELLS = -1;
    public static final int SURFACE_CONTACT = -2;
    public static final int MAX_CELLS = 48;
    public static final StreamCodec<ByteBuf, BeamMeltPacket> CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, p -> p.dimension,
            ByteBufCodecs.INT, p -> p.entityId,
            AcademyStreamCodecs.VEC3, p -> p.contact,
            AcademyStreamCodecs.VEC3, p -> p.direction,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_CELLS)), p -> p.cells, BeamMeltPacket::new);
    public final ResourceLocation dimension;
    public final int entityId;

    public final Vec3 contact, direction;
    public final List<BlockPos> cells;

    public BeamMeltPacket(ResourceLocation dimension, int entityId, Vec3 contact, Vec3 direction, List<BlockPos> cells) {
        this.dimension = dimension;
        this.entityId = entityId;
        this.contact = contact;
        this.direction = direction;
        this.cells = List.copyOf(cells);
    }
}
