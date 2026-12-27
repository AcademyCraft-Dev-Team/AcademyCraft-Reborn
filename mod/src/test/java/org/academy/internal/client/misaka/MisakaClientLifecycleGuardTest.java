package org.academy.internal.client.misaka;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.MessageToMessageDecoder;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MisakaClientLifecycleGuardTest {
    @Test
    void acceptsDispatchFromPacketDecoderToBundlePacker() {
        var channel = new EmbeddedChannel(new ByteToMessageDecoder() {
            @Override
            protected void decode(ChannelHandlerContext context, ByteBuf bytes, List<Object> output) {
                output.add(bytes.readByte());
            }
        }, new MessageToMessageDecoder<Byte>() {
            @Override
            protected void decode(ChannelHandlerContext context, Byte packet, List<Object> output) {
                var walker = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
                output.add(walker.walk(frames -> frames
                        .dropWhile(frame -> frame.getDeclaringClass() != MessageToMessageDecoder.class)
                        .skip(1)
                        .takeWhile(frame -> frame.getDeclaringClass() != ByteToMessageDecoder.class)
                        .toList()));
            }
        });
        try {
            channel.writeInbound(Unpooled.wrappedBuffer(new byte[]{1}));
            List<StackWalker.StackFrame> dispatch = channel.readInbound();
            assertFalse(dispatch.isEmpty());
            for (var frame : dispatch) {
                assertTrue(MisakaClientLifecycleGuard.channelReadDispatch(frame), frame::toString);
            }
        } finally {
            channel.finishAndReleaseAll();
        }
    }
}
