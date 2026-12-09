package org.academy.internal.common.ability;

import io.netty.buffer.Unpooled;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.effect.CutPlane;
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterCut;
import org.academy.internal.common.network.AcceleratorVisualPacket;
import org.academy.internal.common.network.DarkmatterVisualPacket;
import org.academy.internal.common.network.MentaloutVisualPacket;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BatchCVisualContractsTest {
    private static final Identifier DIMENSION = Identifier.withDefaultNamespace("overworld");
    private static final Vec3 POINT = new Vec3(-20.5, 65.25, 33);
    private static final Vec3 FORWARD = new Vec3(0, 0, 1);
    private static final float ROLL = 0.75f;

    @Test
    void cutPlaneRollUsesLocalForwardAxis() {
        var forward = new Vec3(0.6, 0.8, -0.2);
        var original = CutPlane.fromForwardRotation(POINT, forward);
        assertEquals(original, CutPlane.fromForwardAndRoll(POINT, forward, 0));
        for (int sign : new int[]{1, -1}) {
            float roll = sign * (float) (Math.PI / 2);
            var rolled = CutPlane.fromForwardAndRoll(POINT, forward, roll);
            var expected = forward.normalize().cross(original.normal()).scale(sign);
            assertEquals(POINT, rolled.point());
            assertEquals(0, rolled.normal().distanceTo(expected), 1.0e-6);
            assertEquals(0, rolled.normal().dot(forward), 1.0e-6);
            assertEquals(0, rolled.normal().dot(original.normal()), 1.0e-6);
        }
        for (float roll : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> CutPlane.fromForwardAndRoll(POINT, FORWARD, roll));
        }
        for (var invalid : new Vec3[]{Vec3.ZERO, new Vec3(Double.NaN, 0, 1), new Vec3(0, Double.POSITIVE_INFINITY, 1)}) {
            assertThrows(IllegalArgumentException.class, () -> CutPlane.fromForwardAndRoll(POINT, invalid, ROLL));
        }
    }

    @Test
    void slashRollsStayInTheirBandsAndAlternateDiagonalSides() {
        for (int seed = 0; seed < 16; seed++) {
            var actorId = UUID.randomUUID();
            var random = RandomSource.create(seed);
            float previous = Float.NaN;
            float previousDiagonal = 0;
            for (int cast = 0; cast < 20; cast++) {
                var roll = DarkmatterCut.Server.nextSlashRollRadians(actorId, random);
                assertTrue(Float.isFinite(roll));
                double magnitude = Math.abs(Math.toDegrees(roll));
                assertTrue(magnitude <= 12.00001 || magnitude >= 19.99999 && magnitude <= 62.00001);
                if (cast > 0) assertTrue(Math.abs(roll - previous) >= Math.toRadians(18));
                if (magnitude > 12.00001) {
                    if (previousDiagonal != 0) assertTrue(roll * previousDiagonal < 0);
                    previousDiagonal = roll;
                }
                previous = roll;
            }
        }
    }

    @Test
    void darkmatterRollRoundTripsOnlyForSlashKinds() {
        for (var kind : DarkmatterVisualPacket.Kind.values()) {
            var packet = darkmatter(kind, ROLL);
            var copy = roundTrip(DarkmatterVisualPacket.CODEC, packet);
            assertEquals(kind, copy.kind);
            assertEquals(FORWARD, copy.direction);
            assertEquals(POINT, copy.position);
            assertEquals(kind == DarkmatterVisualPacket.Kind.CUT || kind == DarkmatterVisualPacket.Kind.WING_STRIKE
                    ? ROLL : 0.0f, copy.roll);
        }
        var legacy = new DarkmatterVisualPacket(DIMENSION, DarkmatterVisualPacket.Kind.CUT, -1, true,
                POINT, 1, 1, 4, 0, false, 0);
        assertEquals(0.0f, roundTrip(DarkmatterVisualPacket.CODEC, legacy).roll);
        var cut = darkmatter(DarkmatterVisualPacket.Kind.CUT, ROLL);
        rejectUnknownKind(DarkmatterVisualPacket.CODEC, cut);
        var buffer = Unpooled.buffer();
        try {
            DarkmatterVisualPacket.CODEC.encode(buffer, cut);
            buffer.setFloat(buffer.writerIndex() - Float.BYTES, Float.NaN);
            assertThrows(IllegalArgumentException.class, () -> DarkmatterVisualPacket.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class, () -> darkmatter(DarkmatterVisualPacket.Kind.CUT, Float.POSITIVE_INFINITY));
    }

    @Test
    void darkmatterNormalizesHugeVectorsAndRejectsDegenerateOnes() {
        var huge = new Vec3(Double.MAX_VALUE, -Double.MAX_VALUE, 0);
        var expected = new Vec3(1, -1, 0).normalize();
        var contact = new DarkmatterVisualPacket.SurfaceContact(Vec3.ZERO, huge);
        var copy = roundTrip(DarkmatterVisualPacket.CODEC, darkmatterWithVectors(huge, contact));
        assertEquals(0, copy.direction.distanceTo(expected), 1.0e-12);
        assertNotNull(copy.surfaceContact);
        assertEquals(0, copy.surfaceContact.normal().distanceTo(expected), 1.0e-12);

        for (var invalid : new Vec3[]{Vec3.ZERO, new Vec3(1.0e-6, 0, 0), new Vec3(0, Double.MIN_VALUE, 0),
                new Vec3(Double.NaN, 0, 1), new Vec3(0, Double.POSITIVE_INFINITY, 1)}) {
            assertThrows(IllegalArgumentException.class, () -> darkmatterWithVectors(invalid, null));
            assertThrows(IllegalArgumentException.class, () -> new DarkmatterVisualPacket.SurfaceContact(Vec3.ZERO, invalid));
        }
    }

    private static DarkmatterVisualPacket darkmatterWithVectors(
            Vec3 direction, DarkmatterVisualPacket.@org.jspecify.annotations.Nullable SurfaceContact contact) {
        return new DarkmatterVisualPacket(DIMENSION, DarkmatterVisualPacket.Kind.DISASSEMBLE, -1, true,
                POINT, 1, 1, 4, 0, false, 19, null, 0.5f, 0.5f, 0, 1, direction, contact);
    }

    @Test
    void mentaloutCodecPreservesFieldsAndRejectsInvalidInputs() {
        for (var kind : MentaloutVisualPacket.Kind.values()) {
            var packet = new MentaloutVisualPacket(DIMENSION, kind, 1200, -1, POINT, false, 500);
            var copy = roundTrip(MentaloutVisualPacket.CODEC, packet);
            assertEquals(DIMENSION, copy.dimension);
            assertEquals(kind, copy.kind);
            assertEquals(1200, copy.actorEntityId);
            assertEquals(-1, copy.targetEntityId);
            assertEquals(POINT, copy.position);
            assertFalse(copy.active);
            assertEquals(240, copy.durationTicks);
            rejectUnknownKind(MentaloutVisualPacket.CODEC, packet);
        }
        var kind = MentaloutVisualPacket.Kind.PAIN_BLOCK;
        assertEquals(1, new MentaloutVisualPacket(DIMENSION, kind, -1, 0, POINT, true, 0).durationTicks);
        assertThrows(IllegalArgumentException.class, () -> new MentaloutVisualPacket(DIMENSION, kind, -2, 0, POINT, true, 1));
        assertThrows(IllegalArgumentException.class, () -> new MentaloutVisualPacket(DIMENSION, kind, 0, -2, POINT, true, 1));
        assertThrows(IllegalArgumentException.class, () -> new MentaloutVisualPacket(DIMENSION, kind, 0, 0,
                new Vec3(0, Double.NaN, 0), true, 1));
    }

    @Test
    void acceleratorCodecPreservesFieldsAndRejectsInvalidInputs() {
        for (var kind : AcceleratorVisualPacket.Kind.values()) {
            var packet = new AcceleratorVisualPacket(DIMENSION, kind, -1, 4097, POINT, new Vec3(0, 3, 4), 50, 500);
            var copy = roundTrip(AcceleratorVisualPacket.CODEC, packet);
            assertEquals(DIMENSION, copy.dimension);
            assertEquals(kind, copy.kind);
            assertEquals(-1, copy.actorEntityId);
            assertEquals(4097, copy.targetEntityId);
            assertEquals(POINT, copy.origin);
            assertEquals(0, copy.direction.distanceTo(new Vec3(0, 0.6, 0.8)), 1.0e-12);
            assertEquals(32.0f, copy.scale);
            assertEquals(120, copy.durationTicks);
            rejectUnknownKind(AcceleratorVisualPacket.CODEC, packet);
        }
        var kind = AcceleratorVisualPacket.Kind.VECTOR_ACCEL_BURST;
        var min = new AcceleratorVisualPacket(DIMENSION, kind, 0, -1, POINT, FORWARD, 0, 0);
        assertEquals(0.1f, min.scale);
        assertEquals(1, min.durationTicks);
        assertThrows(IllegalArgumentException.class, () -> new AcceleratorVisualPacket(DIMENSION, kind, -2, 0, POINT, FORWARD, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new AcceleratorVisualPacket(DIMENSION, kind, 0, -2, POINT, FORWARD, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new AcceleratorVisualPacket(DIMENSION, kind, 0, 0,
                new Vec3(Double.POSITIVE_INFINITY, 0, 0), FORWARD, 1, 1));
        for (var invalid : new Vec3[]{Vec3.ZERO, new Vec3(Double.NaN, 0, 1), new Vec3(0, Double.POSITIVE_INFINITY, 1)}) {
            assertThrows(IllegalArgumentException.class, () -> new AcceleratorVisualPacket(DIMENSION, kind, 0, 0, POINT, invalid, 1, 1));
        }
        assertThrows(IllegalArgumentException.class, () -> new AcceleratorVisualPacket(DIMENSION, kind, 0, 0,
                POINT, FORWARD, Float.NaN, 1));
    }

    @Test
    void visualCoordinatesAreBoundedOnEveryAxis() {
        double limit = 30_000_000.0;
        var mentalout = MentaloutVisualPacket.Kind.PAIN_BLOCK;
        var accelerator = AcceleratorVisualPacket.Kind.VECTOR_ACCEL_BURST;
        for (var edge : new Vec3[]{new Vec3(limit, -limit, limit), new Vec3(-limit, limit, -limit)}) {
            var mentalPacket = new MentaloutVisualPacket(DIMENSION, mentalout, 0, 0, edge, true, 1);
            var vectorPacket = new AcceleratorVisualPacket(DIMENSION, accelerator, 0, 0, edge, FORWARD, 1, 1);
            assertEquals(edge, roundTrip(MentaloutVisualPacket.CODEC, mentalPacket).position);
            assertEquals(edge, roundTrip(AcceleratorVisualPacket.CODEC, vectorPacket).origin);
        }
        for (double invalid : new double[]{Math.nextUp(limit), Math.nextDown(-limit), Double.MAX_VALUE,
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            for (var point : new Vec3[]{new Vec3(invalid, 0, 0), new Vec3(0, invalid, 0), new Vec3(0, 0, invalid)}) {
                assertThrows(IllegalArgumentException.class, () ->
                        new MentaloutVisualPacket(DIMENSION, mentalout, 0, 0, point, true, 1));
                assertThrows(IllegalArgumentException.class, () ->
                        new AcceleratorVisualPacket(DIMENSION, accelerator, 0, 0, point, FORWARD, 1, 1));
            }
        }
    }

    private static DarkmatterVisualPacket darkmatter(DarkmatterVisualPacket.Kind kind, float roll) {
        return new DarkmatterVisualPacket(DIMENSION, kind, -1, true, POINT, 1, 1, 4, 0, false, 19,
                null, 0.5f, 0.5f, 0, 1, FORWARD, null, roll);
    }

    private static <T> T roundTrip(StreamCodec<io.netty.buffer.ByteBuf, T> codec, T packet) {
        var buffer = Unpooled.buffer();
        try {
            codec.encode(buffer, packet);
            var copy = codec.decode(buffer);
            assertEquals(0, buffer.readableBytes());
            return copy;
        } finally {
            buffer.release();
        }
    }

    private static <T> void rejectUnknownKind(StreamCodec<io.netty.buffer.ByteBuf, T> codec, T packet) {
        var buffer = Unpooled.buffer();
        try {
            codec.encode(buffer, packet);
            Identifier.STREAM_CODEC.decode(buffer);
            buffer.setByte(buffer.readerIndex(), 0xFF);
            buffer.readerIndex(0);
            assertThrows(IllegalArgumentException.class, () -> codec.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
