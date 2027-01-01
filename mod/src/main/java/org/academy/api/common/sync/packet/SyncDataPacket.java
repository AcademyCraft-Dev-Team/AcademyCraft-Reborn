package org.academy.api.common.sync.packet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.common.sync.DataType;
import org.academy.api.common.sync.SyncField;
import org.academy.api.common.sync.SyncKey;
import org.misaka.api.common.network.packet.Clientbound;

import java.util.Objects;

public record SyncDataPacket(Value<?> value) implements Clientbound {
    public static final StreamCodec<ByteBuf, SyncDataPacket> CODEC = StreamCodec.of(
            (buffer, packet) -> packet.value.encode(buffer),
            buffer -> decode(buffer, SyncKey.CODEC.decode(buffer), DataType.CODEC.decode(buffer))
    );

    public static <V> SyncDataPacket of(SyncField<V> field, V data) {
        return new SyncDataPacket(new Value<>(field, data));
    }

    private static <V> SyncDataPacket decode(ByteBuf buffer, SyncKey key, DataType<V> type) {
        return of(new SyncField<>(key, type), type.codec().decode(buffer));
    }

    public record Value<V>(SyncField<V> field, V data) {
        public Value {
            Objects.requireNonNull(field);
            Objects.requireNonNull(data);
        }

        private void encode(ByteBuf buffer) {
            SyncKey.CODEC.encode(buffer, field.key());
            DataType.CODEC.encode(buffer, field.type());
            field.type().codec().encode(buffer, data);
        }
    }
}
