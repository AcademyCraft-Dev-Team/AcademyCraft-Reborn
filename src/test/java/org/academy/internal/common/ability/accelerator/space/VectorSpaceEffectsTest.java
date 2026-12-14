package org.academy.internal.common.ability.accelerator.space;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.Displacement;
import org.academy.internal.common.ability.accelerator.space.VectorTranslation.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.academy.api.server.ability.accelerator.VectorSpaceEffects.TranslationReason.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VectorSpaceEffectsTest {
    private static final Vec3 NORTH = new Vec3(0, 0, -1);
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final double TOLERANCE = 1e-9;

    @Test
    void directBendAndRelayPreserveInstantaneousSpeedWithoutASecondGate() {
        var start = new Vec3(-9.75, 65.25, 4.5);
        var velocity = new Vec3(.125, -.2, -1.25);
        var bend = VectorProjectileFlight.path(start, velocity, null, EAST.scale(23));
        assertTrue(bend.success());
        assertEquals(start, bend.position());
        assertVector(EAST.scale(velocity.length()), bend.velocity());

        var exit = start.add(0, 0, 16);
        var straight = VectorProjectileFlight.path(start, velocity, exit, null);
        assertTrue(straight.success());
        assertEquals(exit, straight.position());
        assertEquals(velocity, straight.velocity());

        var direction = new Vec3(3, 4, -2);
        var turned = VectorProjectileFlight.path(start, velocity, exit, direction);
        assertTrue(turned.success());
        assertEquals(exit, turned.position());
        assertVector(direction.normalize().scale(velocity.length()), turned.velocity());
    }

    @Test
    void directFlightRejectsInvalidPathsWithoutDisclosingAPositionOrVelocity() {
        var start = new Vec3(4, 65, -12);
        var exit = start.add(EAST);
        var invalid = new Vec3(Double.NaN, 0, 1);
        for (var result : List.of(
                VectorProjectileFlight.path(start, NORTH, null, null),
                VectorProjectileFlight.path(start, NORTH, null, Vec3.ZERO),
                VectorProjectileFlight.path(start, NORTH, start, EAST),
                VectorProjectileFlight.path(start, NORTH, exit, invalid),
                VectorProjectileFlight.path(start, NORTH, invalid, null),
                VectorProjectileFlight.path(start, NORTH, exit, UP.scale(Double.POSITIVE_INFINITY)))) {
            assertFalse(result.success());
            assertEquals("invalid_offset", result.reason());
            assertEquals(Vec3.ZERO, result.position());
            assertEquals(Vec3.ZERO, result.velocity());
        }
        assertEquals("out_of_range",
                VectorProjectileFlight.path(start, NORTH, start.add(16, .01, 0), null).reason());
        for (var velocity : List.of(Vec3.ZERO, invalid, UP.scale(128.001))) {
            assertEquals("invalid_target", VectorProjectileFlight.path(start, velocity, exit, EAST).reason());
        }
        assertTrue(VectorProjectileFlight.path(start, NORTH.scale(128), exit, EAST).success());
    }

    @Test
    void directOffsetsRejectInvalidInputsInsteadOfBorrowingSampleClamping() {
        var start = new Vec3(-7.5, 64.5, .5);
        for (var kind : Kind.values()) {
            for (var offset : List.of(Vec3.ZERO, UP.scale(Double.POSITIVE_INFINITY), new Vec3(Double.NaN, 1, 0))) {
                assertEquals(INVALID_OFFSET, VectorTranslation.landing(kind, start, offset, _ -> true).reason());
            }
            int range = kind == Kind.HOSTILE ? 4 : 16;
            var limit = NORTH.scale(range);
            assertEquals(start.add(limit), VectorTranslation.landing(kind, start, limit, _ -> true).destination());
            assertEquals(OUT_OF_RANGE, VectorTranslation.landing(kind, start, limit.add(EAST), _ -> true).reason());
        }
        var fractional = new Vec3(-2.5, .5, 0);
        assertEquals(INVALID_OFFSET, VectorTranslation.landing(Kind.BLOCK, start, fractional, _ -> true).reason());
        assertEquals(start.add(fractional), VectorTranslation.landing(Kind.SELF, start, fractional, _ -> true).destination());
        assertEquals(OUT_OF_RANGE, VectorTranslation.landing(Kind.HOSTILE, start, NORTH.scale(5), _ -> true).reason());
        assertTrue(VectorTranslation.landing(Kind.SELF, start, NORTH.scale(Math.nextUp(16.0)), _ -> true).success());
        assertEquals(OUT_OF_RANGE, VectorTranslation.landing(Kind.SELF, start, NORTH.scale(16.000001), _ -> true).reason());
    }

    @Test
    void directLandingRequiresBothEndpointsAndDisclosesNothingOnFailure() {
        var start = Vec3.atCenterOf(new BlockPos(-30, 70, 11));
        var offset = new Vec3(-2, 3, 0);
        var end = start.add(offset);
        for (var kind : Kind.values()) {
            var accepted = VectorTranslation.landing(kind, start, offset, p -> p.equals(start) || p.equals(end));
            assertTrue(accepted.success());
            assertEquals(end, accepted.destination());
            for (var denied : List.of(start, end)) {
                var rejected = VectorTranslation.landing(kind, start, offset, p -> !p.equals(denied));
                assertEquals(PROTECTED, rejected.reason());
                assertEquals(Vec3.ZERO, rejected.destination());
            }
        }
    }

    @Test
    void displacementUsesFeetAtTeleportAndClampsTheWholeVector() {
        var feet = new Vec3(8, 70, 9);
        var pearl = new Displacement(feet, feet.add(24, 0, 32), "pearl", UUID.randomUUID());
        assertVector(new Vec3(9.6, 0, 12.8), pearl.offset());
        assertVector(new Vec3(3, -4, 2), new Displacement(feet, feet.add(3, -4, 2), "chorus", null).offset());
        assertThrows(IllegalArgumentException.class, () -> new Displacement(feet, feet, "pearl", null));
        assertThrows(IllegalArgumentException.class, () -> new Displacement(feet, feet, "copy", null));
    }

    @Test
    void blockCopiesRoundTheDeltaNotAbsolutePositionsAndRespectTheSphericalCap() {
        var start = new Vec3(-8.4, 70.75, .1);
        assertEquals(new BlockPos(-3, 1, 0),
                new Displacement(start, start.add(-2.5, .5, .49), "chorus", null).blockOffset());
        assertEquals(BlockPos.ZERO, new Displacement(start, start.add(.2, -.4, .1), "academy", null).blockOffset());
        var exact = new Displacement(Vec3.atCenterOf(new BlockPos(3, 2, 1)),
                Vec3.atCenterOf(new BlockPos(-4, 3, 6)), "block", null);
        assertEquals(new BlockPos(-7, 1, 5), exact.blockOffset());
        assertThrows(IllegalArgumentException.class, () -> new Displacement(start, start, "block", UUID.randomUUID()));
        for (var direction : List.of(new Vec3(24, 0, 32), new Vec3(16, 1, 0), new Vec3(25, 25, 25))) {
            var offset = new Displacement(start, start.add(direction), "block", null).blockOffset();
            assertTrue(offset.distSqr(BlockPos.ZERO) <= 256);
            assertTrue(offset.distSqr(BlockPos.ZERO) > 14 * 14);
            assertEquals(BlockPos.ZERO.subtract(offset),
                    new Displacement(start, start.subtract(direction), "block", null).blockOffset());
        }
    }

    @Test
    void relayTurnsNorthToEastWithoutFlatteningGravityOrAimingAtTheCenter() {
        var entry = new Vec3(0, 65, -4);
        var exit = entry.add(8, 0, 0);
        var point = entry.add(.7, -.25, 0);
        var motion = new Vec3(.2, -.12, -1.45);
        var path = VectorSpaceEffects.transformPath(entry, NORTH, exit, EAST, point, motion);
        assertVector(exit.add(0, -.25, .7), path.position());
        assertVector(new Vec3(1.45, -.12, .2), path.velocity());
        assertEquals(motion.length(), path.velocity().length(), TOLERANCE);
    }

    @Test
    void arbitraryRotationAndItsInversePreserveObliqueOffsetAndVelocity() {
        var start = new Vec3(5, 6, 7);
        var end = new Vec3(-2, 8, 1);
        var incoming = new Vec3(1, 2, -3);
        var outgoing = new Vec3(-4, 6, 9);
        var point = start.add(1, 1, 1);
        var velocity = new Vec3(3, 2, -2);
        var out = VectorSpaceEffects.transformPath(start, incoming, end, outgoing, point, velocity);
        assertEquals(0, out.position().subtract(end).dot(outgoing), TOLERANCE);
        var back = VectorSpaceEffects.transformPath(end, outgoing, start, incoming, out.position(), out.velocity());
        assertVector(point, back.position());
        assertVector(velocity, back.velocity());
    }

    @Test
    void parallelOppositeAndVerticalDirectionsRemainWellDefined() {
        for (var direction : new Vec3[]{NORTH, UP, new Vec3(1, 1, 1)}) {
            var opposite = direction.scale(-1);
            var path = VectorSpaceEffects.transformPath(Vec3.ZERO, direction, EAST, opposite, UP, direction);
            assertVector(opposite, path.velocity());
            assertEquals(1, path.position().distanceTo(EAST), TOLERANCE);
            var same = VectorSpaceEffects.transformPath(Vec3.ZERO, direction, EAST, direction, UP, NORTH);
            assertVector(EAST.add(UP), same.position());
            assertVector(NORTH, same.velocity());
        }
        assertThrows(IllegalArgumentException.class, () ->
                VectorSpaceEffects.transformPath(Vec3.ZERO, NORTH, EAST, Vec3.ZERO, UP, NORTH));
        assertThrows(IllegalArgumentException.class, () ->
                VectorSpaceEffects.transformPath(Vec3.ZERO, NORTH, EAST, UP, new Vec3(Double.NaN, 0, 0), NORTH));
    }

    @Test
    void highSpeedShotUsesFirstIntersectionAndOnlyTheUntravelledPartOfTheTick() {
        var motion = NORTH.scale(12);
        var bend = VectorFlightGate.intersection(Vec3.ZERO, motion, NORTH.scale(5), null);
        var relay = VectorFlightGate.intersection(Vec3.ZERO, motion, NORTH.scale(6), NORTH);
        assertEquals(4.0 / 12, bend, TOLERANCE);
        assertEquals(.5, relay, TOLERANCE);
        assertTrue(bend < relay);
        assertEquals(8, motion.length() * (1 - bend), TOLERANCE);
        assertEquals(0, VectorFlightGate.intersection(Vec3.ZERO, motion, Vec3.ZERO, null));
        assertEquals(1, VectorFlightGate.intersection(Vec3.ZERO, motion, motion, NORTH));
    }

    @Test
    void relayOnlyAcceptsFrontFaceWithinDiskAndBendRejectsNearMisses() {
        var center = NORTH.scale(3);
        assertEquals(.5, VectorFlightGate.intersection(EAST.scale(1.5), NORTH.scale(6), center, NORTH));
        assertMiss(EAST.scale(1.501), NORTH.scale(6), center, NORTH);
        assertMiss(NORTH.scale(6), NORTH.scale(-6), center, NORTH);
        assertMiss(Vec3.ZERO, EAST, center, NORTH);
        assertMiss(Vec3.ZERO, NORTH, center, NORTH);
        assertMiss(EAST.scale(1.01), NORTH.scale(6), center, null);
        assertMiss(Vec3.ZERO, Vec3.ZERO, center, null);
    }

    private static void assertMiss(Vec3 start, Vec3 motion, Vec3 center, Vec3 incoming) {
        assertEquals(Double.POSITIVE_INFINITY, VectorFlightGate.intersection(start, motion, center, incoming));
    }

    private static void assertVector(Vec3 expected, Vec3 actual) {
        assertEquals(0, expected.distanceTo(actual), TOLERANCE);
    }
}
