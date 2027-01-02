package org.academy.api.common.vanilla;

import org.misaka.api.common.network.packet.Clientbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public class OpenScreenPacket implements Clientbound {
    public static final StreamCodec<ByteBuf, OpenScreenPacket> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            OpenScreenPacket::getScreenName,
            ByteBufCodecs.BYTE_ARRAY,
            OpenScreenPacket::getDataPayload,
            OpenScreenPacket::new
    );

    private final String screenName;
    private final byte[] dataPayload;

    public OpenScreenPacket(String screenName, byte[] dataPayload) {
        this.screenName = screenName;
        this.dataPayload = dataPayload;
    }

    public OpenScreenPacket(String screenName) {
        this(screenName, new byte[0]);
    }

    public String getScreenName() {
        return screenName;
    }

    public byte[] getDataPayload() {
        return dataPayload;
    }
}
