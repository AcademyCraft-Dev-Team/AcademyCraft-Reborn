package org.academy.internal.common.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.misaka.api.common.network.PlayChannel;
import java.util.ArrayList;
import java.util.List;

public record TemporalVisualFields(ResourceLocation dimension, List<Field> fields) {
    public static final int PARTICLE = 1;
    public static final int BLOCK_ENTITY = 2;
    public static final int WEATHER = 4;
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
    public static final PlayChannel.Clientbound<TemporalVisualFields> CHANNEL =
            new PlayChannel.Clientbound<>(AcademyCraft.academy("temporal_visual_fields"), "1", CODEC, false);

    public record Field(int channels, double scale, double x, double y, double z, double radius) {
    }
}
