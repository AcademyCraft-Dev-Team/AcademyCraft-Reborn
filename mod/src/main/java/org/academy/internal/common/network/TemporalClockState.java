package org.academy.internal.common.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.misaka.api.common.network.PlayChannel;

public record TemporalClockState(ResourceLocation dimension, long dimensionTime, long serverTime, double dimensionRate,
                                 double serverRate, double clientRate) {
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
    public static final PlayChannel.Clientbound<TemporalClockState> CHANNEL =
            new PlayChannel.Clientbound<>(AcademyCraft.academy("temporal_clock_state"), "1", CODEC, false);
}
