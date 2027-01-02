package org.academy.internal.client.render.erosion;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.FastColor.ARGB32;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.client.structure.StructureTerrainOcclusion;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.erosion.ErosionFragment;
import org.jspecify.annotations.Nullable;
import java.util.Arrays;

import static org.academy.api.client.render.state.LightCoordsUtil.*;

public final class VoxelLighting {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final ThreadLocal<int[]> QUEUE = ThreadLocal.withInitial(() -> new int[MaterialGrid.VOLUME]);
    private final @Nullable BlockAndTintGetter level;
    private final @Nullable BlockAndTintGetter surroundings;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final @Nullable Probe[] cache = new Probe[64];
    private final boolean ao;
    private int @Nullable [] indirect;
    private long indirectKey;

    VoxelLighting(@Nullable BlockAndTintGetter level, boolean ao) {
        this.level = level;
        this.ao = ao;
        surroundings = level instanceof StructureTerrainOcclusion.Region region ? region.academy$ambientOcclusionView() : level;
    }

    public static VoxelLighting current() {
        var mc = Minecraft.getInstance();
        return new VoxelLighting(mc.level, mc.options.ambientOcclusion().get());
    }

    private static int offset(int step, int side) {
        return step == 0 ? side : step < 0 ? 1 : 0;
    }

    static float local(MaterialGrid grid, Vec3 vertex, Direction face) {
        int x = Mth.floor(vertex.x * 16 + .5), y = Mth.floor(vertex.y * 16 + .5), z = Mth.floor(vertex.z * 16 + .5);
        int dx = face.getStepX(), dy = face.getStepY(), dz = face.getStepZ();
        int covered = 0;
        for (int side = 0; side < 4; side++) {
            int a = side & 1, b = side >> 1;
            int i = x - offset(dx, a), j = y - offset(dy, dx == 0 ? b : a), k = z - offset(dz, b);
            if (grid.solid(i, j, k)) covered++;
        }
        return covered == 4 ? 1 : 1 - covered * .2f;
    }

    private Probe probe(int x, int y, int z) {
        int index = (x & 3) | (y & 3) << 2 | (z & 3) << 4;
        long key = BlockPos.asLong(x, y, z);
        var known = cache[index];
        if (known != null && known.key == key) return known;
        if (surroundings == null || level == null) return new Probe(key, MaterialGrid.EMPTY, LightTexture.FULL_BRIGHT, false);
        cursor.set(x, y, z);
        var state = surroundings.getBlockState(cursor);
        var cell = level instanceof ErodedBlocks.View projection ? projection.erosionAt(cursor) : ErosionRegion.cell(level, cursor, state);
        if (cell != null) state = cell.state();
        var grid = cell != null ? cell.solid() : state.isSolidRender(surroundings, cursor) ? MaterialGrid.FULL
                : state.canOcclude() && BeamErosion.hasMaterialModel(state) ? BeamErosion.original(state) : MaterialGrid.EMPTY;
        int light = LevelRenderer.getLightColor(level, state, cursor);
        return cache[index] = new Probe(key, grid, light, cell != null);
    }

    private boolean blocked(int x, int y, int z) {
        return probe(x >> 4, y >> 4, z >> 4).grid.solid(x & 15, y & 15, z & 15);
    }

    private int transmitted(Probe host, int x, int y, int z) {
        int block = smoothBlock(host.light), sky = smoothSky(host.light);
        for (var dir : DIRECTIONS) {
            int dx = dir.getStepX(), dy = dir.getStepY(), dz = dir.getStepZ();
            int i = x & 15, j = y & 15, k = z & 15;
            int distance = 0;
            do {
                i += dx;
                j += dy;
                k += dz;
                distance++;
            } while ((i | j | k) >= 0 && (i | j | k) < 16 && !host.grid.solid(i, j, k));
            if ((i | j | k) >= 0 && (i | j | k) < 16) continue;
            var mouth = probe((x >> 4) + dx, (y >> 4) + dy, (z >> 4) + dz);
            if (mouth.grid.solid(i & 15, j & 15, k & 15)) continue;
            block = Math.max(block, smoothBlock(mouth.light) - distance);
            sky = Math.max(sky, smoothSky(mouth.light) - distance);
        }
        if (block == 0 && sky == 0) return indirect(host, x, y, z);
        return smoothPack(block, sky);
    }

    private int indirect(Probe host, int x, int y, int z) {
        int start = (x & 15) | (y & 15) << 4 | (z & 15) << 8;
        var values = indirect;
        if (values == null || indirectKey != host.key) {
            if (values == null) indirect = values = new int[MaterialGrid.VOLUME];
            Arrays.fill(values, -1);
            indirectKey = host.key;
        }
        if (values[start] >= 0) return values[start];
        int[] queue = QUEUE.get();
        values[start] = 0;
        queue[0] = start;
        int end = 1, block = 0, sky = 0;
        for (int at = 0; at < end; at++) {
            int cell = queue[at];
            for (var dir : DIRECTIONS) {
                int dx = dir.getStepX(), dy = dir.getStepY(), dz = dir.getStepZ();
                int i = (cell & 15) + dx, j = (cell >> 4 & 15) + dy, k = (cell >> 8) + dz;
                if ((i | j | k) < 0 || (i | j | k) >= 16) {
                    var mouth = probe((x >> 4) + dx, (y >> 4) + dy, (z >> 4) + dz);
                    if (mouth.grid.solid(i & 15, j & 15, k & 15)) continue;
                    block = Math.max(block, smoothBlock(mouth.light));
                    sky = Math.max(sky, smoothSky(mouth.light));
                } else {
                    int next = i | j << 4 | k << 8;
                    if (values[next] >= 0 || host.grid.solid(i, j, k)) continue;
                    values[next] = 0;
                    queue[end++] = next;
                }
            }
        }
        int light = smoothPack(block * 2 / 3, sky * 2 / 3);
        for (int i = 0; i < end; i++) values[queue[i]] = light;
        return light;
    }

    private int openLight(Probe cell, int x, int y, int z) {
        return cell.eroded ? transmitted(cell, x, y, z) : cell.light;
    }

    @Nullable Sample terrain(int x, int y, int z, Direction normal, boolean eroded, boolean ambient) {
        int dx = normal.getStepX(), dy = normal.getStepY(), dz = normal.getStepZ();
        int block = 0, sky = 0, open = 0;
        boolean affected = eroded;
        for (int side = 0; side < 4; side++) {
            int a = side & 1, b = side >> 1;
            int i = x - offset(dx, a), j = y - offset(dy, dx == 0 ? b : a), k = z - offset(dz, b);
            var cell = probe(i >> 4, j >> 4, k >> 4);
            affected |= cell.eroded;
            if (cell.grid.solid(i & 15, j & 15, k & 15)) continue;
            int light = openLight(cell, i, j, k);
            block += smoothBlock(light);
            sky += smoothSky(light);
            open++;
        }
        if (!affected) return null;
        int light = open == 0 ? 0 : smoothPack(block / open, sky / open);
        return new Sample(light, ao && ambient ? 1 - (4 - open) * .2f : 1);
    }

    private int smooth(double x, double y, double z) {
        int bx = Mth.floor(x - .5), by = Mth.floor(y - .5), bz = Mth.floor(z - .5);
        double fx = x - bx - .5, fy = y - by - .5, fz = z - bz - .5;
        double block = 0, sky = 0, weight = 0;
        for (int corner = 0; corner < 8; corner++) {
            int i = corner & 1, j = corner >> 1 & 1, k = corner >> 2;
            double w = (i == 0 ? 1 - fx : fx) * (j == 0 ? 1 - fy : fy) * (k == 0 ? 1 - fz : fz);
            if (w == 0) continue;
            var cell = probe(bx + i, by + j, bz + k);
            if (cell.grid == MaterialGrid.FULL) continue;
            int light = cell.light;
            if (cell.grid != MaterialGrid.EMPTY) {
                int u = Math.clamp(Mth.floor((x - bx - i) * 16), 0, 15);
                int v = Math.clamp(Mth.floor((y - by - j) * 16), 0, 15);
                int t = Math.clamp(Mth.floor((z - bz - k) * 16), 0, 15);
                if (cell.grid.solid(u, v, t)) continue;
                light = openLight(cell, (bx + i) * 16 + u, (by + j) * 16 + v, (bz + k) * 16 + t);
            }
            block += smoothBlock(light) * w;
            sky += smoothSky(light) * w;
            weight += w;
        }
        return weight == 0 ? 0 : smoothPack((int) Math.round(block / weight), (int) Math.round(sky / weight));
    }

    public Sample moving(Vec3 world, Vec3 normal) {
        return moving(world, normal, 1);
    }

    Sample piece(Vec3 origin, ErosionFragment.Piece piece, Vec3 point, Vec3 normal) {
        var scale = piece.size();
        var corrected = new Vec3(normal.x / scale.x, normal.y / scale.y, normal.z / scale.z).normalize();
        var worldNormal = new Vec3(piece.rotation().transform(corrected.toVector3f()));
        return moving(origin.add(piece.point(point)), worldNormal,
                local(piece.grid(), point, Direction.getNearest(normal)));
    }

    Sample moving(Vec3 world, Vec3 normal, float localShade) {
        double x = world.x + normal.x / 32, y = world.y + normal.y / 32, z = world.z + normal.z / 32;
        int light = smooth(x, y, z);
        if (!ao) return new Sample(light, 1);
        int occupied = 0;
        var axis = Direction.getNearest(normal.x, normal.y, normal.z).getAxis();
        for (int corner = 0; corner < 4; corner++) {
            double a = (corner & 1) == 0 ? -.07 : .07, b = corner < 2 ? -.07 : .07;
            double dx = axis == Direction.Axis.X ? 0 : a;
            double dy = axis == Direction.Axis.Y ? 0 : axis == Direction.Axis.X ? a : b;
            double dz = axis == Direction.Axis.Z ? 0 : b;
            if (blocked(Mth.floor((x + dx) * 16), Mth.floor((y + dy) * 16), Mth.floor((z + dz) * 16))) occupied++;
        }
        return new Sample(light, Math.max(.2f, localShade * (1 - occupied * .18f)));
    }

    public record Sample(int light, float shade) {
        public int color(int color) {
            return shade == 1 ? color : ARGB32.color(ARGB32.alpha(color), (int) (ARGB32.red(color) * shade),
                    (int) (ARGB32.green(color) * shade), (int) (ARGB32.blue(color) * shade));
        }

        public Sample emitting(int emission) {
            if (emission == 0) return this;
            return new Sample(smoothPack(Math.max(smoothBlock(light), emission << 4), smoothSky(light)),
                    shade + (1 - shade) * (emission / 15f));
        }
    }

    private record Probe(long key, MaterialGrid grid, int light, boolean eroded) {
    }
}
