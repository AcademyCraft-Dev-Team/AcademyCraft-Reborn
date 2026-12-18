package org.academy.api.common.ability;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public enum WingPose {
    IDLE,
    SLOW,
    FAST;

    public static final StreamCodec<ByteBuf, WingPose> STREAM_CODEC =
            ByteBufCodecs.idMapper(index -> values()[index], Enum::ordinal);
}
