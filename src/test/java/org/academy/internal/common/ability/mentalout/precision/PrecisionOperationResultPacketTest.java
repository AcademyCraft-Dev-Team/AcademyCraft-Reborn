package org.academy.internal.common.ability.mentalout.precision;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PrecisionOperationResultPacketTest {
    @Test
    void resultPacketRoundTripsStructuredErrorLocation() {
        var packet = new PrecisionOperationManager.ResultPacket(
                2,
                PrecisionOperationManager.FeedbackType.ERROR,
                41L,
                PrecisionGraph.Diagnostic.CLIENT_TIMEOUT,
                17,
                1,
                3
        );
        var decoded = roundTrip(PrecisionOperationManager.ResultPacket.CODEC, packet);

        assertEquals(2, decoded.slot());
        assertEquals(PrecisionOperationManager.FeedbackType.ERROR, decoded.type());
        assertEquals(41L, decoded.revision());
        assertEquals(PrecisionGraph.Diagnostic.CLIENT_TIMEOUT, decoded.diagnostic());
        assertEquals(17, decoded.nodeId());
        assertEquals(1, decoded.port());
        assertEquals(3, decoded.affectedCount());
    }

    @Test
    void savePacketRoundTripsOneProgramAndRevision() {
        var packet = new PrecisionOperationManager.SavePacket(3, 91L, new byte[]{4, 8, 15, 16});
        var decoded = roundTrip(PrecisionOperationManager.SavePacket.CODEC, packet);

        assertEquals(3, decoded.slot());
        assertEquals(91L, decoded.expectedRevision());
        assertArrayEquals(new byte[]{4, 8, 15, 16}, decoded.program());
    }

    @Test
    void syncPacketRoundTripsTheWholeBook() {
        var packet = new PrecisionOperationManager.SyncPacket(new byte[]{23, 42, 108});
        var decoded = roundTrip(PrecisionOperationManager.SyncPacket.CODEC, packet);

        assertArrayEquals(new byte[]{23, 42, 108}, decoded.book());
    }

    @Test
    void invalidPayloadLengthFailsBeforeAllocatingOrReadingThePayload() {
        var buffer = Unpooled.buffer();
        try {
            for (var length : new int[]{-1, 3, Integer.MAX_VALUE}) {
                buffer.clear();
                ByteBufCodecs.VAR_INT.encode(buffer, length);
                buffer.writeByte(1);
                assertThrows(DecoderException.class, () -> PrecisionOperationManager.SyncPacket.CODEC.decode(buffer));
                assertEquals(1, buffer.readableBytes());
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    void missingLegacyPayloadsAndDiagnosticsHaveStableWireDefaults() {
        var save = new PrecisionOperationManager.SavePacket(0, 1L, null);
        var sync = new PrecisionOperationManager.SyncPacket(null);
        var result = new PrecisionOperationManager.ResultPacket(0, null, 1L, null, -1, -1, -2);
        assertEquals(0, roundTrip(PrecisionOperationManager.SavePacket.CODEC, save).program().length);
        assertEquals(0, roundTrip(PrecisionOperationManager.SyncPacket.CODEC, sync).book().length);
        var decoded = roundTrip(PrecisionOperationManager.ResultPacket.CODEC, result);
        assertEquals(PrecisionOperationManager.FeedbackType.ERROR, decoded.type());
        assertEquals(PrecisionGraph.Diagnostic.MALFORMED, decoded.diagnostic());
        assertEquals(0, decoded.affectedCount());
    }

    private static <T> T roundTrip(StreamCodec<ByteBuf, T> codec, T packet) {
        var buffer = Unpooled.buffer();
        try {
            codec.encode(buffer, packet);
            var decoded = codec.decode(buffer);
            assertEquals(0, buffer.readableBytes());
            return decoded;
        } finally {
            buffer.release();
        }
    }
}
