package org.misaka.api.common.network.packet;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.network.codec.StreamCodec;

public final class PacketBytes {
    private static final int MAX_RETAINED = 16 * 1024;
    private static final ThreadLocal<ByteBuf> SCRATCH = new ThreadLocal<>();

    private PacketBytes() {}

    public static <P> byte[] encode(StreamCodec<ByteBuf, P> codec, P packet) {
        var buffer = SCRATCH.get();
        if (buffer == null) buffer = Unpooled.buffer();
        else SCRATCH.set(null);
        try {
            codec.encode(buffer, packet);
            return ByteBufUtil.getBytes(buffer, buffer.readerIndex(), buffer.readableBytes(), true);
        } finally {
            if (buffer.refCnt() == 1 && buffer.capacity() <= MAX_RETAINED && SCRATCH.get() == null) {
                SCRATCH.set(buffer.clear());
            } else {
                buffer.release();
            }
        }
    }

    public static <P> P decode(StreamCodec<ByteBuf, P> codec, byte[] bytes) {
        var buffer = Unpooled.wrappedBuffer(bytes).asReadOnly();
        try {
            return codec.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    static byte[] read(ByteBuf source) {
        var bytes = new byte[source.readableBytes()];
        source.readBytes(bytes);
        return bytes;
    }
}
