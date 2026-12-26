package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

final class MusicActionCodecs {
    private MusicActionCodecs() {
    }

    static <T extends Enum<T>> StreamCodec<ByteBuf, T> byOrdinal(T[] actions) {
        return ByteBufCodecs.idMapper(index -> {
            if (index < 0 || index >= actions.length) {
                throw new DecoderException("Invalid music action index: " + index);
            }
            return actions[index];
        }, Enum::ordinal);
    }
}
