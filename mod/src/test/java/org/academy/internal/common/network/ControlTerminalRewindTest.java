package org.academy.internal.common.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.common.network.ControlTerminalPackets.Operation;
import org.academy.internal.common.network.ControlTerminalPackets.Options;
import org.academy.internal.common.network.ControlTerminalPackets.Result;
import org.academy.internal.common.network.ControlTerminalPackets.RewindRequest;
import org.academy.internal.common.network.ControlTerminalPackets.RewindState;
import org.academy.internal.common.network.ControlTerminalPackets.Scope;
import org.academy.internal.common.network.ControlTerminalPackets.Timeline;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ControlTerminalRewindTest {
    @Test
    void roundTripsSelectionAndPlaybackState() {
        var options = new Options(Scope.SPHERE, TemporalTimeline.Profile.WORLD, 16, 120, 0.5);
        var id = UUID.randomUUID();
        roundTrip(RewindRequest.CODEC, new RewindRequest(Operation.RECORD, options, null));
        roundTrip(RewindRequest.CODEC, new RewindRequest(Operation.REWIND, options, id));
        roundTrip(RewindState.CODEC, new RewindState(Options.DEFAULT, null, List.of(), Result.NONE));
        roundTrip(RewindState.CODEC, new RewindState(options, id, List.of(
                new Timeline(UUID.randomUUID(), Scope.ENTITY, "Target", TemporalTimeline.Profile.MOTION,
                        TemporalTimeline.Mode.RECORDING, 200, 0),
                new Timeline(id, Scope.SPHERE, "0, 64, 0", options.profile(),
                        TemporalTimeline.Mode.REWINDING, 43, 2)), Result.REWINDING));
    }

    @Test
    void enforcesRecordingAndPlaybackLimits() {
        var world = TemporalTimeline.Profile.WORLD;
        assertEquals(TemporalTimeline.Profile.MOTION, Options.DEFAULT.profile());
        assertTrue(new Options(Scope.SPHERE, world, 1, 1, 0.25).valid());
        assertTrue(new Options(Scope.SPHERE, world, 64, 200, 4).valid());
        for (double speed : new double[]{0.24, 4.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertFalse(new Options(Scope.SPHERE, world, 8, 100, speed).valid());
        }
        assertFalse(new Options(Scope.SPHERE, world, 0, 100, 1).valid());
        assertFalse(new Options(Scope.SPHERE, world, 65, 100, 1).valid());
        assertFalse(new Options(Scope.SPHERE, world, 8, 0, 1).valid());
        assertFalse(new Options(Scope.SPHERE, world, 8, 201, 1).valid());
    }

    private static <T> void roundTrip(StreamCodec<FriendlyByteBuf, T> codec, T value) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buffer, value);
            assertEquals(value, codec.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }
}
