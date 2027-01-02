package org.academy.api.common.geometry;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class MaterialGridTest {
    @Test
    void restoringAQuarterTurnRotatesBothTheBoreAndItsHeat() {
        var hole = MaterialGrid.box(1, 4, 8, 3, 9, 16);
        var grid = MaterialGrid.FULL.subtract(hole).withHeat(MaterialHeat.COLD.touch(hole, 41));
        var rotated = grid.rotate(Rotation.CLOCKWISE_90);
        assertFalse(rotated.solid(7, 4, 1));
        assertTrue(rotated.solid(1, 4, 8));
        assertEquals(41, rotated.heat().lastTick());
        assertTrue(rotated.heat().patches().getFirst().cells().solid(7, 4, 1));
        assertTrue(rotated.rotate(Rotation.COUNTERCLOCKWISE_90).sameOccupancy(grid));
        assertTrue(rotated.rotate(Rotation.CLOCKWISE_90).sameOccupancy(grid.rotate(Rotation.CLOCKWISE_180)));
    }

    @Test
    void movingObliqueCapsulesMatchBruteForceVoxelDistances() {
        var rng = new Random(641);
        var grid = MaterialGrid.box(1, 0, 1, 15, 13, 16);
        for (int ray = 0; ray < 40; ray++) {
            var start = new Vec3(rng.nextDouble() * 2 - 1, rng.nextDouble() * 2 - 1, rng.nextDouble() * 2 - 1);
            var end = new Vec3(rng.nextDouble() * 2, rng.nextDouble() * 2, rng.nextDouble() * 2);
            var step = end.subtract(start);
            double radius = .1 + rng.nextDouble() * .7;
            var cut = grid.carve(start, end, radius, MaterialGrid.UNIT);
            for (int z = 0; z < 16; z++)
                for (int y = 0; y < 16; y++)
                    for (int x = 0; x < 16; x++) {
                        var point = new Vec3((x + .5) / 16, (y + .5) / 16, (z + .5) / 16);
                        var nearest = start.add(step.scale(Math.clamp(point.subtract(start).dot(step) / step.lengthSqr(), 0, 1)));
                        assertEquals(grid.solid(x, y, z) && point.distanceToSqr(nearest) > radius * radius, cut.solid(x, y, z));
                    }
        }
    }

    @Test
    void fullDepthCrossSectionsMatchFiniteCapsulesInAllThreeAxes() {
        var slab = MaterialGrid.box(0, 0, 0, 16, 8, 16);
        var reference = new AABB(0, 0, 0, 1, 1, 1);
        for (var axis : Direction.Axis.values())
            for (double radius : new double[]{.125, .625, .71875}) {
                var center = new Vec3(.3125, .4375, .71875);
                var a = center.with(axis, 72);
                var b = center.with(axis, -24);
                assertTrue(slab.carve(a, b, radius, MaterialGrid.UNIT).sameOccupancy(slab.carve(a, b, radius, reference)));
                var first = slab.melt(a, b, radius, MaterialGrid.UNIT, slab, 10);
                var shorter = first.melt(a, b.with(axis, -1), radius, MaterialGrid.UNIT, slab, 15);
                assertTrue(first.sameOccupancy(shorter));
                assertTrue(first.heat().patches().getFirst().cells().sameOccupancy(shorter.heat().patches().getFirst().cells()));
                var capped = a.with(axis, .5);
                assertTrue(slab.carve(capped, b, radius, MaterialGrid.UNIT).sameOccupancy(slab.carve(capped, b, radius, reference)));
            }
    }

    @Test
    void heatOnlyFollowsRemovedMaterialAndNeverAddsFacesAcrossTheBore() {
        var slab = MaterialGrid.box(0, 0, 0, 16, 8, 16);
        assertTrue(slab.thermalFaces(slab).stream().allMatch(face -> face.finish() == MaterialGrid.Finish.ORIGINAL));
        var a = new Vec3(.5, .25, -1);
        var b = a.add(0, 0, 3);
        var bored = slab.carve(a, b, .125, MaterialGrid.UNIT);
        assertFalse(bored.touchesBeam(a, b, .125, MaterialGrid.UNIT));
        assertTrue(bored.touchesBeam(a.add(.1, 0, 0), b.add(.1, 0, 0), .125, MaterialGrid.UNIT));
        var faces = bored.thermalFaces(slab);
        assertTrue(faces.stream().anyMatch(f -> f.finish() == MaterialGrid.Finish.CHARRED && f.normal() == Direction.NORTH));
        assertTrue(faces.stream().anyMatch(f -> f.finish() == MaterialGrid.Finish.MOLTEN));
        assertTrue(faces.stream().filter(f -> f.finish() == MaterialGrid.Finish.MOLTEN)
                .noneMatch(f -> f.a().y == .5 && f.normal() == Direction.UP || f.normal().getAxis() == Direction.Axis.Z));
        assertEquals(bored.faces().stream().mapToDouble(f -> f.a().distanceTo(f.b()) * f.a().distanceTo(f.d())).sum(),
                faces.stream().mapToDouble(f -> f.a().distanceTo(f.b()) * f.a().distanceTo(f.d())).sum(), 1e-8);
    }

    @Test
    void halfBlocksBondOnlyWhereTheirOccupiedFacesMeet() {
        var lower = MaterialGrid.box(0, 0, 0, 16, 8, 16);
        var upper = MaterialGrid.box(0, 8, 0, 16, 16, 16);
        assertEquals(2048, lower.count());
        assertEquals(2048, upper.count());
        for (var side : Direction.Plane.HORIZONTAL) {
            assertFalse(lower.touches(upper, side));
            assertTrue(lower.touches(lower, side));
        }
        assertFalse(lower.touches(upper, Direction.UP));
        assertTrue(upper.touches(lower, Direction.UP));
        var a = new Vec3(.5, .75, -1);
        assertSame(lower, lower.carve(a, a.add(0, 0, 3), 3 / 16., MaterialGrid.UNIT));
    }

    @Test
    void tunnelHasEmptyAxisSolidRimAndAnIdempotentVolume() {
        var a = new Vec3(.5, .5, -1);
        var b = new Vec3(.5, .5, 2);
        var grid = MaterialGrid.FULL.carve(a, b, 3 / 16., MaterialGrid.UNIT);
        assertEquals(4096 - 32 * 16, grid.count());
        assertNull(grid.shape().clip(a, b, BlockPos.ZERO));
        assertNotNull(grid.shape().clip(a.add(.22, 0, 0), b.add(.22, 0, 0), BlockPos.ZERO));
        assertNull(grid.sweptShape(new Vec3(.03, .03, .03)).clip(a, b, BlockPos.ZERO));
        assertNotNull(grid.sweptShape(new Vec3(.24, .24, .24)).clip(a, b, BlockPos.ZERO));
        var block = grid.sweptBlockShape(new Vec3(.03, .03, .03));
        assertNull(block.clip(a, b, BlockPos.ZERO));
        var hit = block.clip(a.add(.32, 0, 0), b.add(.32, 0, 0), BlockPos.ZERO);
        assertNotNull(hit);
        assertEquals(0, hit.getLocation().z, 1e-8);
        assertSame(grid, grid.carve(a, b, 3 / 16., MaterialGrid.UNIT));
        assertEquals(1, grid.components().size());
        var restored = MaterialGrid.CODEC.parse(JsonOps.INSTANCE, MaterialGrid.CODEC.encodeStart(JsonOps.INSTANCE, grid)
                .getOrThrow()).getOrThrow();
        assertEquals(grid.faces(), restored.faces());
    }

    @Test
    void aDisconnectedSliceOwnsEachCellOnceAndFacesWindOutward() {
        var grid = MaterialGrid.FULL;
        for (int y = 0; y < 16; y++) {
            var a = new Vec3(7.5 / 16., (y + .5) / 16., -1);
            grid = grid.carve(a, a.add(0, 0, 3), .04, MaterialGrid.UNIT);
        }
        var parts = grid.components();
        assertEquals(2, parts.size());
        assertEquals(grid.count(), parts.stream().mapToInt(MaterialGrid::count).sum());
        assertFalse(parts.getFirst().touches(MaterialGrid.FULL, Direction.EAST));
        assertEquals(6, parts.getFirst().faces().size());
        for (var face : grid.faces())
            assertTrue(face.b().subtract(face.a()).cross(face.d().subtract(face.a()))
                    .dot(Vec3.atLowerCornerOf(face.normal().getUnitVec3i())) > 0);
    }
}
