package org.academy.api.common.geometry;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.academy.api.common.geometry.MaterialGrid.*;
import static org.junit.jupiter.api.Assertions.*;

class MaterialMesherTest {
    private static final Direction[] DIRECTIONS = Direction.values();

    private static void assertUnchanged(MaterialGrid grid, Vec3 a, Vec3 b, double radius, AABB bounds) {
        assertFalse(grid.touchesBeam(a, b, radius, bounds));
        assertSame(grid, grid.carve(a, b, radius, bounds));
        assertSame(grid, grid.melt(a, b, radius, bounds, FULL, 50));
    }

    private static MaterialGrid randomBoxes(int seed) {
        var random = new Random(seed);
        var grid = EMPTY;
        for (int i = 0; i < 20; i++) {
            int x = random.nextInt(SIZE), y = random.nextInt(SIZE), z = random.nextInt(SIZE);
            grid = grid.union(box(x, y, z, random.nextInt(x + 1, 17), random.nextInt(y + 1, 17), random.nextInt(z + 1, 17)));
        }
        return grid;
    }

    private static void verify(MaterialGrid grid, MaterialGrid original) {
        var removed = original.subtract(grid);
        var rim = grid.bordering(removed);
        var actual = rasterize(grid.thermalFaces(original));
        for (int z = 0; z < SIZE; z++)
            for (int y = 0; y < SIZE; y++)
                for (int x = 0; x < SIZE; x++) {
                    boolean solid = grid.solid(x, y, z);
                    boolean charred = false;
                    for (var dir : DIRECTIONS) {
                        charred |= solid && removed.solid(x + dir.getStepX(), y + dir.getStepY(), z + dir.getStepZ());
                    }
                    assertEquals(charred, rim.solid(x, y, z));
                    for (var dir : DIRECTIONS) {
                        int i = x + dir.getStepX(), j = y + dir.getStepY(), k = z + dir.getStepZ();
                        int expected = !solid || grid.solid(i, j, k) ? 0 : removed.solid(i, j, k) ? 3 : charred ? 2 : 1;
                        assertEquals(expected, actual[dir.ordinal()][x | y << 4 | z << 8]);
                    }
                }
    }

    private static int[][] rasterize(List<Face> faces) {
        int[][] cells = new int[DIRECTIONS.length][VOLUME];
        for (var face : faces) {
            var normal = Vec3.atLowerCornerOf(face.normal().getUnitVec3i());
            var u = face.b().subtract(face.a());
            var v = face.d().subtract(face.a());
            assertTrue(u.cross(v).dot(normal) > 0);
            assertEquals(face.c(), face.a().add(u).add(v));
            int width = (int) (u.length() * SIZE), height = (int) (v.length() * SIZE);
            for (int i = 0; i < width; i++)
                for (int j = 0; j < height; j++) {
                    var p = face.a().scale(SIZE).add(u.normalize().scale(i + .5)).add(v.normalize().scale(j + .5))
                            .subtract(normal.scale(.5));
                    int index = (int) p.x | (int) p.y << 4 | (int) p.z << 8;
                    var side = cells[face.normal().ordinal()];
                    assertEquals(0, side[index]);
                    side[index] = 1 + face.finish().ordinal();
                }
        }
        return cells;
    }

    @Test
    void packedRowsPreserveEveryExposedCellAndFinish() {
        verify(FULL, FULL);
        verify(EMPTY, FULL);
        var edges = box(15, 15, 15, 16, 16, 16).union(box(0, 0, 0, 1, 1, 1));
        verify(edges, FULL);
        verify(FULL.subtract(edges), FULL);
        verify(box(0, 1, 0, 1, 2, 1), box(15, 0, 0, 16, 1, 1));
        for (int seed = 0; seed < 24; seed++) {
            var original = seed % 2 == 0 ? FULL : FULL.subtract(box(4, 8, 0, 16, 16, 16));
            var cuts = randomBoxes(seed);
            verify(original.subtract(cuts), original);
            verify(cuts, cuts);
        }
    }

    @Test
    void concurrentBuildersNeverPublishScratchData() throws Exception {
        var shapes = IntStream.range(0, 16).mapToObj(MaterialMesherTest::randomBoxes).toList();
        var expected = shapes.stream().map(shape -> FULL.subtract(shape).thermalFaces(FULL)).toList();
        try (var workers = Executors.newFixedThreadPool(4)) {
            var runs = IntStream.range(0, 128).mapToObj(i -> workers.submit(() -> {
                int sample = i % shapes.size();
                var solid = FULL.subtract(shapes.get(sample));
                var faces = solid.thermalFaces(FULL);
                assertEquals(expected.get(sample), faces);
                assertSame(faces, solid.withHeat(MaterialHeat.COLD.touch(shapes.get(sample), 12)).thermalFaces(FULL));
                assertEquals(6, box(0, 0, 0, 1, 1, 1).faces().size());
            })).toList();
            for (var run : runs) run.get();
        }
    }

    @Test
    void malformedCapsulesCannotRemoveMaterialOrReheatAnExistingHole() {
        var a = new Vec3(.5, .5, -1);
        var b = new Vec3(.5, .5, 2);
        var grid = FULL.melt(a, b, .125, UNIT, FULL, 10);
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MAX_VALUE}) {
            for (var axis : Direction.Axis.values()) {
                var end = b.with(axis, bad);
                assertFalse(grid.repeatsBore(a, end, .125, UNIT, FULL));
                assertUnchanged(grid, a, end, .125, UNIT);
                assertUnchanged(grid, end, b, .125, UNIT);
            }
            assertUnchanged(grid, a, b, bad, UNIT);
        }
        assertUnchanged(grid, a, b, .125, new AABB(0, 0, 0, 0, 1, 1));
        assertUnchanged(grid, a, b, .125, new AABB(0, 0, 0, 1, Double.POSITIVE_INFINITY, 1));
        assertUnchanged(grid, a, b, 0, UNIT);
        assertUnchanged(grid, a, b, -.01, UNIT);
        assertTrue(grid.touchesBeam(new Vec3(.1, .1, .1), new Vec3(.1, .1, .1), .1, UNIT));
    }

    @Test
    void combinedBeamPassMatchesSeparateRemovalHeatAndContactQueries() {
        var random = new Random(4167);
        var slab = box(0, 0, 0, 16, 8, 16);
        var body = new AABB(-.4, -.1, -.2, .4, 1.3, .2);
        for (int i = 0; i < 150; i++) {
            var original = i % 3 == 0 ? slab : FULL;
            var bounds = i % 2 == 0 ? UNIT : body;
            var a = new Vec3(random.nextDouble() - .25, random.nextDouble(), -.5);
            var b = i % 5 == 0 ? a.add(0, 0, 2) : new Vec3(random.nextDouble(), random.nextDouble(), 1.1);
            double radius = random.nextDouble(.025, .4);
            var current = i % 4 == 0 ? original.carve(a, b, radius, bounds) : original;
            var cut = current.carve(a, b, radius, bounds);
            var melt = current.melt(a, b, radius, bounds, original, 40);
            assertTrue(cut.sameOccupancy(melt));
            double step = Math.max(bounds.getXsize(), Math.max(bounds.getYsize(), bounds.getZsize())) / SIZE;
            boolean near = cut.touchesBeam(a, b, radius + step, bounds);
            if (cut == current && (current.count() == original.count() || !near || !original.touchesBeam(a, b, radius, bounds))) {
                assertSame(current, melt);
                continue;
            }
            var expected = FULL.subtract(FULL.carve(a, b, radius + 2.5 * step, bounds));
            assertTrue(expected.sameOccupancy(melt.heat().patches().getFirst().cells()));
            assertEquals(near, melt.repeatsBore(a, b, radius, bounds, original));
            if (near) assertSame(melt, melt.melt(a, b, radius, bounds, original, 40));
        }
    }
}
