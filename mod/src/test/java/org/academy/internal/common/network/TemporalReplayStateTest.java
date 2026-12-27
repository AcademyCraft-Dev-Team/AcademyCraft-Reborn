package org.academy.internal.common.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.time.TemporalTimeline.Mode;
import org.academy.api.server.time.TemporalTimeline.Profile;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TemporalReplayStateTest {
    private static final ResourceLocation DIMENSION = ResourceLocation.withDefaultNamespace("overworld");

    @Test
    void roundTripsAllScopesAndModesWithoutLosingFractionalTime() {
        var id = UUID.randomUUID();
        for (var mode : Mode.values()) {
            for (var profile : Profile.values()) {
                roundTrip(new TemporalReplayState(DIMENSION, id, mode, 8, 13.75, UUID.randomUUID(), Vec3.ZERO, 0, profile));
                roundTrip(new TemporalReplayState(DIMENSION, id, mode, 512, 518.25, null, new Vec3(-3, 40, 6.5), 12, profile));
                var level = new TemporalReplayState(DIMENSION, id, mode, 3, 4.5, null, Vec3.ZERO, 0, profile);
                assertTrue(level.dimensionWide());
                roundTrip(level);
            }
        }
    }

    @Test
    void motionUsesTheUnextendedCursor() {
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
        for (double radius : new double[]{-1, 65, Double.NaN}) {
            assertThrows(IllegalArgumentException.class, () ->
                    new TemporalReplayState(DIMENSION, id, Mode.RECORDING, 0, 0, null, Vec3.ZERO, radius));
        }
        assertThrows(IllegalArgumentException.class, () ->
                new TemporalReplayState(DIMENSION, id, Mode.RECORDING, 0, 0, null, new Vec3(1, 0, 0), 0));
        assertThrows(IllegalArgumentException.class, () ->
                new TemporalReplayState(DIMENSION, id, Mode.RECORDING, 0, 0, id, Vec3.ZERO, 1));
    }
}
