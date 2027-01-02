package org.academy.internal.client.render.erosion;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialGrid.Face;
import org.academy.api.common.geometry.MaterialHeat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class VoxelFaces {
    private static final int MAX_CUT_SPAN = 8;
    private static final Cache<List<Face>, Mesh> MESHES = CacheBuilder.newBuilder().weakKeys().maximumWeight(65536)
            .weigher((List<Face> source, Mesh mesh) -> 1 + mesh.faces.size()).build();

    private VoxelFaces() {
    }

    static List<Face> of(MaterialGrid grid, MaterialGrid original) {
        var source = grid.thermalFaces(original);
        if (source.isEmpty()) return source;
        var heat = grid.heat();
        var cached = MESHES.getIfPresent(source);
        if (cached != null && cached.matches(heat)) return cached.faces;
        var masks = heat.patches().stream().map(MaterialHeat.Patch::cells).toList();
        var result = new ArrayList<Face>(source.size());
        int[] patches = new int[MaterialGrid.SIZE * MaterialGrid.SIZE];
        for (var face : source) {
            if (face.finish() == MaterialGrid.Finish.ORIGINAL) {
                result.add(face);
                continue;
            }
            split(face, masks, patches, result);
        }
        var faces = List.copyOf(result);
        MESHES.put(source, new Mesh(masks, faces));
        return faces;
    }

    static float temperature(MaterialHeat heat, Face face, double now) {
        if (face.finish() == MaterialGrid.Finish.ORIGINAL || heat.patches().isEmpty()) return 0;
        int cell = firstCell(face);
        return heat.at(cell & 15, cell >> 4 & 15, cell >> 8, now);
    }

    private static int firstCell(Face face) {
        var n = face.normal();
        int x = (int) (face.a().x * 16) - Math.max(0, n.getStepX());
        int y = (int) (face.a().y * 16) - Math.max(0, n.getStepY());
        int z = (int) (face.a().z * 16) - Math.max(0, n.getStepZ());
        return x | y << 4 | z << 8;
    }

    private static int stride(Vec3 step) {
        return step.x != 0 ? 1 : step.y != 0 ? 16 : 256;
    }

    private static void split(Face face, List<MaterialGrid> masks, int[] patches, List<Face> result) {
        int width = (int) Math.round(face.a().distanceTo(face.b()) * MaterialGrid.SIZE);
        int height = (int) Math.round(face.a().distanceTo(face.d()) * MaterialGrid.SIZE);
        int span = face.finish() == MaterialGrid.Finish.MOLTEN ? MAX_CUT_SPAN : MaterialGrid.SIZE;
        if (width <= span && height <= span && (masks.isEmpty() || width * height == 1)) {
            result.add(face);
            return;
        }
        var du = face.b().subtract(face.a()).scale(1. / width);
        var dv = face.d().subtract(face.a()).scale(1. / height);
        if (masks.isEmpty()) Arrays.fill(patches, 0, width * height, 0);
        else {
            int start = firstCell(face), uStep = stride(du), vStep = stride(dv);
            for (int j = 0; j < height; j++)
                for (int i = 0; i < width; i++) {
                    int cell = start + i * uStep + j * vStep;
                    int patch = 0;
                    while (patch < masks.size() && !masks.get(patch).solid(cell & 15, cell >> 4 & 15, cell >> 8))
                        patch++;
                    patches[j * width + i] = patch;
                }
        }
        for (int j = 0; j < height; j++)
            for (int i = 0; i < width; i++) {
                int patch = patches[j * width + i];
                if (patch < 0) continue;
                int w = 1, h = 1;
                while (w < span && i + w < width && patches[j * width + i + w] == patch) w++;
                rows:
                while (h < span && j + h < height) {
                    for (int u = 0; u < w; u++) {
                        if (patches[(j + h) * width + i + u] != patch) break rows;
                    }
                    h++;
                }
                if (w == width && h == height) {
                    result.add(face);
                    return;
                }
                for (int v = 0; v < h; v++) {
                    int from = (j + v) * width + i;
                    Arrays.fill(patches, from, from + w, -1);
                }
                var a = face.a().add(du.scale(i)).add(dv.scale(j));
                var b = a.add(du.scale(w));
                var delta = dv.scale(h);
                result.add(new Face(face.normal(), a, b, b.add(delta), a.add(delta), face.finish()));
            }
    }

    private record Mesh(List<MaterialGrid> masks, List<Face> faces) {
        boolean matches(MaterialHeat heat) {
            if (masks.size() != heat.patches().size()) return false;
            for (int i = 0; i < masks.size(); i++) {
                if (!masks.get(i).sameOccupancy(heat.patches().get(i).cells())) return false;
            }
            return true;
        }
    }
}
