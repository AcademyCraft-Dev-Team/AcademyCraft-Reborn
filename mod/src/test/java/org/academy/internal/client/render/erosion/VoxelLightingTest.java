package org.academy.internal.client.render.erosion;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.state.LightCoordsUtil;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoxelLightingTest {
    private static double area(MaterialGrid.Face face) {
        return face.a().distanceTo(face.b()) * face.a().distanceTo(face.d());
    }

    @Test
    void contactIsOnTheOutwardLayerForAllSixNormals() {
        var center = new Vec3(.5, .5, .5);
        for (var dir : Direction.values()) {
            var step = dir.getNormal();
            int x = step.getX() < 0 ? 7 : 8;
            int y = step.getY() < 0 ? 7 : 8;
            int z = step.getZ() < 0 ? 7 : 8;
            var corner = MaterialGrid.box(x, y, z, x + 1, y + 1, z + 1);
            assertEquals(.8f, VoxelLighting.local(corner, center, dir), 1e-6);
            assertEquals(1, VoxelLighting.local(corner, center, dir.getOpposite()));
            assertEquals(1, VoxelLighting.local(corner.subtract(corner), center, dir));
        }
    }

    @Test
    void hotFacesKeepTheSkyAndOnlyRaiseBlockLight() {
        var dark = new VoxelLighting.Sample(LightCoordsUtil.smoothPack(17, 83), .35f);
        assertSame(dark, dark.emitting(0));
        var warm = dark.emitting(9);
        assertEquals(83, LightCoordsUtil.smoothSky(warm.light()));
        assertEquals(144, LightCoordsUtil.smoothBlock(warm.light()));
        assertTrue(warm.shade() > dark.shade() && warm.shade() < 1);
        var bright = dark.emitting(15);
        assertEquals(1, bright.shade());
        assertEquals(240, LightCoordsUtil.smoothBlock(bright.light()));
        assertEquals(bright.light(), bright.emitting(3).light());
    }

    @Test
    void mergedBoresGetInteriorSamplesWithoutExpandingEveryVoxel() {
        var grid = MaterialGrid.FULL.subtract(MaterialGrid.box(6, 6, 0, 10, 10, 16));
        var faces = VoxelFaces.of(grid, MaterialGrid.FULL);
        assertSame(faces, VoxelFaces.of(grid, MaterialGrid.FULL));
        var source = grid.thermalFaces(MaterialGrid.FULL);
        assertEquals(source.size() + 4, faces.size());
        for (var face : faces) {
            var normal = Vec3.atLowerCornerOf(face.normal().getNormal());
            assertTrue(face.b().subtract(face.a()).cross(face.d().subtract(face.a())).dot(normal) > 0);
            if (face.finish() != MaterialGrid.Finish.MOLTEN) continue;
            assertTrue(face.a().z == .5 || face.c().z == .5);
        }
        assertEquals(source.stream().mapToDouble(VoxelLightingTest::area).sum(), faces.stream().mapToDouble(VoxelLightingTest::area).sum());
    }

    @Test
    void reheatingPartOfAMergedCutOnlyLightsTheRetainedCellsOnEverySide() {
        var core = MaterialGrid.box(2, 2, 2, 14, 14, 14);
        var cold = VoxelFaces.of(core, MaterialGrid.FULL);
        var patch = MaterialGrid.box(2, 2, 2, 6, 6, 6).union(MaterialGrid.box(9, 9, 9, 14, 14, 14));
        var heat = MaterialHeat.COLD.touch(core, 0).touch(patch, 1500);
        var hot = core.withHeat(heat);
        var split = VoxelFaces.of(hot, MaterialGrid.FULL);
        assertNotSame(cold, split);
        assertEquals(cold.stream().mapToDouble(VoxelLightingTest::area).sum(),
                split.stream().mapToDouble(VoxelLightingTest::area).sum());
        assertSame(split, VoxelFaces.of(hot.withHeat(heat.retime(1600)), MaterialGrid.FULL));
        for (var dir : Direction.values()) {
            double lit = 0, dim = 0;
            for (var face : split) {
                if (face.normal() != dir) continue;
                var normal = Vec3.atLowerCornerOf(dir.getNormal());
                var u = face.b().subtract(face.a());
                var v = face.d().subtract(face.a());
                var intensity = VoxelFaces.temperature(heat, face, 1500);
                if (intensity == 1) lit += area(face);
                else dim += area(face);
                assertEquals(0, VoxelFaces.temperature(heat, face, 4000));
                for (int i = 0; i < u.length() * 16; i++)
                    for (int j = 0; j < v.length() * 16; j++) {
                        var center = face.a().add(u.normalize().scale((i + .5) / 16))
                                .add(v.normalize().scale((j + .5) / 16)).subtract(normal.scale(1. / 32));
                        assertEquals(heat.at(center, 1500), intensity);
                    }
            }
            double brightCells = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 25 : 16;
            assertEquals(brightCells / 256, lit);
            assertEquals((144 - brightCells) / 256, dim);
        }
        assertEquals(cold, VoxelFaces.of(core, MaterialGrid.FULL));
    }

    @Test
    void charredLipsRespectThinHeatStripsAndDoNotAlterOriginalFaces() {
        var grid = MaterialGrid.FULL.subtract(MaterialGrid.box(4, 5, 0, 12, 10, 16));
        var strip = MaterialGrid.box(5, 4, 0, 7, 5, 1);
        var heat = MaterialHeat.COLD.touch(strip, 0);
        var faces = VoxelFaces.of(grid.withHeat(heat), MaterialGrid.FULL);
        double hot = 0;
        for (var face : faces) {
            if (VoxelFaces.temperature(heat, face, 1) == 0) continue;
            assertTrue(face.finish() != MaterialGrid.Finish.ORIGINAL);
            if (face.normal() != Direction.NORTH) continue;
            assertEquals(MaterialGrid.Finish.CHARRED, face.finish());
            hot += area(face);
        }
        assertEquals(2. / 256, hot);
    }
}
