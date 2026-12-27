package org.academy.internal.common.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

import java.util.ArrayList;
import java.util.List;

public record TemporalVisualFields(ResourceLocation dimension, List<Field> fields) implements CustomPacketPayload {
    public static final int PARTICLE = 1;
    public static final int BLOCK_ENTITY = 2;
    public static final int WEATHER = 4;

    public record Field(int channels, double scale, double x, double y, double z, double radius) {}

    public static final Type<TemporalVisualFields> TYPE = new Type<>(AcademyCraft.academy("temporal_visual_fields"));
    public static final StreamCodec<FriendlyByteBuf, TemporalVisualFields> CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeResourceLocation(packet.dimension());
                buf.writeVarInt(packet.fields().size());
                for (var field : packet.fields()) {
                    buf.writeByte(field.channels());
                    buf.writeDouble(field.scale());
                    buf.writeDouble(field.x());
                    buf.writeDouble(field.y());
                    buf.writeDouble(field.z());
                    buf.writeDouble(field.radius());
                }
            },
            buf -> {
                var dimension = buf.readResourceLocation();
                int size = buf.readVarInt();
                if (size < 0 || size > buf.readableBytes() / (1 + 5 * Double.BYTES)) {
                    throw new IllegalArgumentException("Invalid temporal field count");
                }
                var fields = new ArrayList<Field>(size);
                for (int i = 0; i < size; i++) {
                    fields.add(new Field(buf.readUnsignedByte(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                            buf.readDouble(), buf.readDouble()));
                }
                return new TemporalVisualFields(dimension, List.copyOf(fields));
            });

    @Override
    public Type<TemporalVisualFields> type() {
        return TYPE;
    }
}
