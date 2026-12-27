package org.academy.internal.common.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public record TemporalClockState(ResourceLocation dimension, long dimensionTime, long serverTime, double dimensionRate,
                                 double serverRate, double clientRate) implements CustomPacketPayload {
    public static final Type<TemporalClockState> TYPE = new Type<>(AcademyCraft.academy("temporal_clock_state"));
    public static final StreamCodec<FriendlyByteBuf, TemporalClockState> CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeResourceLocation(packet.dimension());
                buf.writeVarLong(packet.dimensionTime());
                buf.writeVarLong(packet.serverTime());
                buf.writeDouble(packet.dimensionRate());
                buf.writeDouble(packet.serverRate());
                buf.writeDouble(packet.clientRate());
            },
            buf -> new TemporalClockState(buf.readResourceLocation(), buf.readVarLong(), buf.readVarLong(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble()));

    @Override
    public Type<TemporalClockState> type() {
        return TYPE;
    }
}
