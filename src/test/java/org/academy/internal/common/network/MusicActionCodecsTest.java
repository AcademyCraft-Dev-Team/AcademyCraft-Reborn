package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.common.network.MusicAccountPackets.AccountAction;
import org.academy.internal.common.network.MusicJukeboxPackets.JukeboxAction;
import org.academy.internal.common.network.MusicRoomPackets.RoomAction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MusicActionCodecsTest {
    @Test
    void roomActionsKeepTheirWireOrdinalsAndRejectUnknownActions() {
        checkActions(RoomAction.values(), RoomAction.CODEC);
    }

    @Test
    void accountActionsKeepTheirWireOrdinalsAndRejectUnknownActions() {
        checkActions(AccountAction.values(), AccountAction.CODEC);
    }

    @Test
    void jukeboxActionsKeepTheirWireOrdinalsAndRejectUnknownActions() {
        checkActions(JukeboxAction.values(), JukeboxAction.CODEC);
    }

    private static <T extends Enum<T>> void checkActions(T[] actions, StreamCodec<ByteBuf, T> codec) {
        var buffer = Unpooled.buffer();
        try {
            for (var action : actions) {
                codec.encode(buffer.clear(), action);
                assertEquals(action.ordinal(), ByteBufCodecs.VAR_INT.decode(buffer));
                assertFalse(buffer.isReadable());
                assertSame(action, codec.decode(buffer.readerIndex(0)));
                assertFalse(buffer.isReadable());
            }
            for (var index : new int[]{-1, actions.length}) {
                ByteBufCodecs.VAR_INT.encode(buffer.clear(), index);
                assertThrows(DecoderException.class, () -> codec.decode(buffer));
            }
        } finally {
            buffer.release();
        }
    }
}
