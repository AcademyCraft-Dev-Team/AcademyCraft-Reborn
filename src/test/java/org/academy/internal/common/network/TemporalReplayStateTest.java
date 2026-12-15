package org.academy.internal.common.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.time.TemporalTimeline.Mode;
import org.academy.api.server.time.TemporalTimeline.Profile;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TemporalReplayStateTest {
    private static final Identifier DIMENSION = Identifier.withDefaultNamespace("overworld");

    @Test
    void roundTripsBothScopesAndAllModesWithoutLosingFractionalTime() {
        var id = UUID.randomUUID();
        for (var mode : Mode.values()) {
            for (var profile : Profile.values()) {
                roundTrip(new TemporalReplayState(DIMENSION, id, mode, 8, 13.75, UUID.randomUUID(), Vec3.ZERO, 0, profile));
                roundTrip(new TemporalReplayState(DIMENSION, id, mode, 512, 518.25, null, new Vec3(-3, 40, 6.5), 12, profile));
            }
        }
    }

    @Test
    void motionAndOldClientsUseTheUnextendedCursor() {
        var packet = new TemporalReplayState(DIMENSION, UUID.randomUUID(), Mode.RECORDING, 0, 0, null, Vec3.ZERO, 6);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TemporalReplayState.CODEC.encode(buffer, packet);
            assertEquals(Profile.MOTION, packet.profile());
            buffer.writeEnum(Profile.WORLD);
            assertEquals(Profile.WORLD, TemporalReplayState.CODEC.decode(buffer).profile());
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    private static void roundTrip(TemporalReplayState packet) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TemporalReplayState.CODEC.encode(buffer, packet);
            assertEquals(packet, TemporalReplayState.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsInvalidScopesAndOutOfWindowSamples() {
        var id = UUID.randomUUID();
        for (double time : new double[]{0, 202, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () ->
                    new TemporalReplayState(DIMENSION, id, Mode.REWINDING, 1, time, null, Vec3.ZERO, 4));
        }
        for (double radius : new double[]{-1, 0, 65, Double.NaN}) {
            assertThrows(IllegalArgumentException.class, () ->
                    new TemporalReplayState(DIMENSION, id, Mode.RECORDING, 0, 0, null, Vec3.ZERO, radius));
        }
    }
}
