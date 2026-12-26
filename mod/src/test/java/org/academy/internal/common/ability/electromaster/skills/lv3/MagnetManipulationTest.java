package org.academy.internal.common.ability.electromaster.skills.lv3;

import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.api.client.render.vfxgraph.curve.CurveEmission;
import org.academy.api.client.render.vfxgraph.curve.CurveFactories;
import org.academy.internal.client.render.vfxgraph.arc.ArcCurve;
import org.academy.internal.client.render.vfxgraph.arc.ArcCurveFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MagnetManipulationTest {
    @Test
    void hoveringConnectsBothFeetToTheSameSupportWithAlignedHalosAndCores() {
        var previous = CurveFactories.get();
        CurveFactories.register(new ArcCurveFactory());
        try {
            var first = supportArcs(42);
            var next = supportArcs(43);
            assertEquals(4, first.count());
            for (int i = 0; i < 4; i += 2) {
                var halo = assertInstanceOf(ArcCurve.class, first.arc(i));
                var core = assertInstanceOf(ArcCurve.class, first.arc(i + 1));
                assertEquals(17, halo.size());
                assertEquals(halo.size(), core.size());
                assertEquals((i - 1) * 0.144f, halo.x(0), 1e-6f);
                assertEquals(0.18f, halo.y(0));
                assertEquals(-1.25f, halo.y(halo.size() - 1));
                assertEquals(0f, halo.x(halo.size() - 1));
                assertEquals(0f, halo.z(halo.size() - 1));
                assertEquals(0.06f, halo.width(0), 1e-6f);
                assertEquals(0.0168f, core.width(0), 1e-6f);
                assertTrue(halo.r() < core.r() && halo.a() < core.a());
                assertEquals(0f, halo.driftSpeed());
                assertEquals(0f, core.noiseStrength());
                assertNotEquals(halo.x(4), next.arc(i).x(4));
                for (int point = 0; point < halo.size(); point++) {
                    assertEquals(halo.x(point), core.x(point));
                    assertEquals(halo.y(point), core.y(point));
                    assertEquals(halo.z(point), core.z(point));
                }
            }
        } finally {
            CurveFactories.register(previous);
        }
    }

    private static CurveBuffer supportArcs(long seed) {
        var buffer = new CurveBuffer();
        MagnetManipulation.Client.MagneticLevitationVfxClient.emitSupport(
                new CurveEmission(buffer, 1, 4, 96, "electricity"), new Vec3(0, -1.25, 0), 0, 0.6f, seed);
        return buffer;
    }

    @Test
    void movementUsesTheReferenceSpeedTowardTheServerTarget() {
        var velocity = MagnetManipulation.calculateMoveVelocity(
                Vec3.ZERO,
                new Vec3(0, 0, 10),
                new Vec3(1, 0, 0)
        );

        assertEquals(MagnetManipulation.MOVE_SPEED_PER_TICK, velocity.length(), 1.0e-9);
        assertEquals(0, velocity.x, 1.0e-9);
        assertEquals(MagnetManipulation.MOVE_SPEED_PER_TICK, velocity.z, 1.0e-9);
    }

    @Test
    void movementFallsBackToLookDirectionAtTheTarget() {
        var velocity = MagnetManipulation.calculateMoveVelocity(
                new Vec3(2, 3, 4),
                new Vec3(2, 3, 4),
                new Vec3(0, 1, 0)
        );

        assertEquals(MagnetManipulation.MOVE_SPEED_PER_TICK, velocity.y, 1.0e-9);
    }

    @Test
    void movementSlowsInsideTheArrivalDistance() {
        var velocity = MagnetManipulation.calculatePullVelocity(
                new Vec3(0.4, 0, 0),
                Vec3.ZERO,
                new Vec3(0.5, 0, 0),
                new Vec3(1, 0, 0),
                1.0,
                0.75
        );

        assertEquals(0.1, velocity.x, 1.0e-9);
    }

    @Test
    void controlledBlocksReuseTheMagnetHomingProfile() {
        var current = new Vec3(0.2, 0.1, 0.0);
        var origin = new Vec3(1.0, 2.0, 3.0);
        var target = new Vec3(4.0, 2.5, 3.0);
        var fallback = new Vec3(1.0, 0.0, 0.0);

        assertEquals(
                MagnetManipulation.calculatePullVelocity(
                        current, origin, target, fallback, 0.9, 0.45),
                MagnetManipulation.calculateControlledBlockVelocity(
                        current, origin, target, fallback, 0.9, 0.45)
        );
    }

    @Test
    void wheelScrollAdjustsAndClampsTheControlledHoldDistance() {
        assertTrue(MagnetManipulation.HOLD_DISTANCE_STEP > MagnetManipulation.TARGET_STOP_DISTANCE,
                "A notch must clear the pull stop tolerance");
        assertEquals(MagnetManipulation.TARGET_FRONT_DISTANCE + MagnetManipulation.HOLD_DISTANCE_STEP,
                MagnetManipulation.resolveHoldDistance(MagnetManipulation.TARGET_FRONT_DISTANCE, 1), 1.0e-9);
        assertEquals(MagnetManipulation.TARGET_FRONT_DISTANCE - MagnetManipulation.HOLD_DISTANCE_STEP,
                MagnetManipulation.resolveHoldDistance(MagnetManipulation.TARGET_FRONT_DISTANCE, -1), 1.0e-9);
        assertEquals(MagnetManipulation.HOLD_DISTANCE_MAX,
                MagnetManipulation.resolveHoldDistance(MagnetManipulation.HOLD_DISTANCE_MAX, 1), 1.0e-9);
        assertEquals(MagnetManipulation.HOLD_DISTANCE_MIN,
                MagnetManipulation.resolveHoldDistance(MagnetManipulation.HOLD_DISTANCE_MIN, -1), 1.0e-9);
        assertEquals(MagnetManipulation.TARGET_FRONT_DISTANCE,
                MagnetManipulation.resolveHoldDistance(Double.NaN, 1), 1.0e-9);
        assertEquals(MagnetManipulation.TARGET_FRONT_DISTANCE,
                MagnetManipulation.resolveHoldDistance(MagnetManipulation.TARGET_FRONT_DISTANCE, Double.NaN), 1.0e-9);
    }

    @Test
    void ironPathDetectionDoesNotTreatEveryMetalAsIron() {
        assertTrue(MagnetManipulation.isIronRelatedPath("iron_ore"));
        assertTrue(MagnetManipulation.isIronRelatedPath("raw_iron_block"));
        assertTrue(MagnetManipulation.isIronRelatedPath("iron_horse_armor"));
        assertTrue(MagnetManipulation.hasMagneticKeyword("forge:storage_blocks/steel"));
        assertFalse(MagnetManipulation.isIronRelatedPath("copper_block"));
        assertFalse(MagnetManipulation.isIronRelatedPath("netherite_block"));
    }

    @Test
    void toolRequirementTagsDoNotMakeBlocksMagnetic() {
        assertFalse(MagnetManipulation.isMagneticTagPath("incorrect_for_iron_tool"));
        assertFalse(MagnetManipulation.isMagneticTagPath("needs_iron_tool"));
        assertTrue(MagnetManipulation.isMagneticTagPath("storage_blocks/iron"));
        assertTrue(MagnetManipulation.isMagneticTagPath("ores/magnetite"));
    }
}
