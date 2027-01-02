package org.academy.internal.common.network;

import org.misaka.api.common.network.packet.Clientbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class BeamMeltPacket implements Clientbound {
    public static final int OPENED_CELLS = -1;
    public static final int SURFACE_CONTACT = -2;
    public static final StreamCodec<ByteBuf, BeamMeltPacket> CODEC = StreamCodec.composite(
            Identifier.STREAM_CODEC, p -> p.dimension,
            ByteBufCodecs.INT, p -> p.entityId,
            Vec3.STREAM_CODEC, p -> p.contact,
            Vec3.STREAM_CODEC, p -> p.direction,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(48)), p -> p.cells, BeamMeltPacket::new);
    public final Identifier dimension;
    public final int entityId;
    /** Relative to the target's feet for an entity contact. */
    public final Vec3 contact, direction;
    public final List<BlockPos> cells;

    public BeamMeltPacket(Identifier dimension, int entityId, Vec3 contact, Vec3 direction, List<BlockPos> cells) {
        this.dimension = dimension;
        this.entityId = entityId;
        this.contact = contact;
        this.direction = direction;
        this.cells = List.copyOf(cells);
    }
}
