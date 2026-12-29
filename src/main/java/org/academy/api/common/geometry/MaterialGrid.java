package org.academy.api.common.geometry;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CubeVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.LinkedHashMap;

/** Immutable occupancy in a part's local coordinates. Face contacts are the only material bonds. */
public final class MaterialGrid {
    public static final int SIZE = 16;
    public static final int VOLUME = SIZE * SIZE * SIZE;
    public static final AABB UNIT = new AABB(0, 0, 0, 1, 1, 1);
    public static final MaterialGrid FULL;
    public static final MaterialGrid EMPTY = new MaterialGrid(new BitSet());
    private static final Codec<MaterialGrid> OCCUPANCY = Codec.LONG_STREAM.comapFlatMap(stream -> {
        long[] words = stream.limit(65).toArray();
        return words.length <= 64 ? DataResult.success(new MaterialGrid(BitSet.valueOf(words)))
                : DataResult.error(() -> "Material grid exceeds 4096 cells");
    }, grid -> Arrays.stream(grid.bits.toLongArray()));
    private static final Codec<MaterialGrid> HEATED = RecordCodecBuilder.create(i -> i.group(
            OCCUPANCY.fieldOf("solid").forGetter(g -> g),
            MaterialHeat.codec(OCCUPANCY).fieldOf("heat").forGetter(MaterialGrid::heat)).apply(i, MaterialGrid::withHeat));
    public static final Codec<MaterialGrid> CODEC = Codec.either(OCCUPANCY, HEATED).xmap(
            e -> e.map(g -> g, g -> g), g -> g.heat.patches().isEmpty()
                    ? Either.left(g) : Either.right(g));

    static {
        var filled = new BitSet(VOLUME);
        filled.set(0, VOLUME);
        FULL = new MaterialGrid(filled);
    }

    private final BitSet bits;
    private final int count;
    private final MaterialHeat heat;
    private volatile VoxelShape shape;
    private volatile List<Face> faces;
    private record ThermalMesh(MaterialGrid original, List<Face> faces) {}
    private volatile ThermalMesh thermalMesh;
    private volatile List<MaterialGrid> components;
    private record Sweep(Vec3 radius, VoxelShape shape) {}
    private volatile Sweep sweep;
    private volatile Sweep blockSweep;
    private record Bore(Vec3 start, Vec3 end, double radius, AABB bounds, MaterialGrid original, MaterialGrid footprint,
                        AxisBore axis) {}
    private volatile Bore bore;

    private MaterialGrid(BitSet bits) {
        this(bits, MaterialHeat.COLD);
    }

    private MaterialGrid(BitSet bits, MaterialHeat heat) {
        this.bits = bits;
        this.heat = heat;
        count = bits.cardinality();
    }

    public int count() { return count; }
    public MaterialHeat heat() { return heat; }
    public MaterialGrid withHeat(MaterialHeat value) {
        if (heat == value) return this;
        var result = new MaterialGrid(bits, value);
        result.shape = shape;
        result.sweep = sweep;
        result.blockSweep = blockSweep;
        result.faces = faces;
        result.thermalMesh = thermalMesh;
        var known = components;
        if (known != null) result.components = known.size() == 1 ? List.of(result) : known;
        result.bore = bore;
        return result;
    }
    public boolean sameOccupancy(MaterialGrid grid) { return bits == grid.bits || bits.equals(grid.bits); }
    private record AxisBore(int axis, double u, double v, double radius) {}
    private static final ThreadLocal<LinkedHashMap<AxisBore, MaterialGrid>> AXIS_MASKS =
            ThreadLocal.withInitial(LinkedHashMap::new);

    // A beam spanning the entire cell has the same cross-section in every layer of an axial bore.
    private static AxisBore axisBore(Vec3 start, Vec3 end, double radius) {
        int axis;
        if (start.x == end.x && start.z == end.z && spansUnit(start.y, end.y)) axis = 1;
        else if (start.y == end.y && start.z == end.z && spansUnit(start.x, end.x)) axis = 0;
        else if (start.x == end.x && start.y == end.y && spansUnit(start.z, end.z)) axis = 2;
        else return null;
        double u = axis == 0 ? start.y : start.x, v = axis == 2 ? start.y : start.z;
        return new AxisBore(axis, u, v, radius);
    }

    private static MaterialGrid axisMask(AxisBore key) {
        var cache = AXIS_MASKS.get();
        var mask = cache.get(key);
        if (mask != null) return mask;
        int axis = key.axis;
        var bits = new BitSet(VOLUME);
        for (int j = 0; j < SIZE; j++) for (int i = 0; i < SIZE; i++) {
            double du = (i + .5) / SIZE - key.u, dv = (j + .5) / SIZE - key.v;
            if (du*du + dv*dv > key.radius*key.radius) continue;
            for (int k = 0; k < SIZE; k++) {
                int x = axis == 0 ? k : i, y = axis == 0 ? i : axis == 1 ? k : j, z = axis == 2 ? k : j;
                bits.set(x | y << 4 | z << 8);
            }
        }
        mask = bits.isEmpty() ? EMPTY : new MaterialGrid(bits);
        if (cache.size() >= 128) cache.pollFirstEntry();
        cache.put(key, mask);
        return mask;
    }

    private static boolean spansUnit(double start, double end) {
        return Math.min(start, end) <= 0 && Math.max(start, end) >= 1;
    }

    public boolean repeatsBore(Vec3 start, Vec3 end, double radius, AABB bounds, MaterialGrid original) {
        var recent = bore;
        return recent != null && recent.original == original && recent.radius == radius && recent.bounds.equals(bounds)
                && ((recent.start.equals(start) && recent.end.equals(end))
                || recent.axis != null && recent.axis.equals(axisBore(start, end, radius)));
    }
    boolean containsAll(MaterialGrid grid) {
        if (count == grid.count) return sameOccupancy(grid);
        if (count < grid.count) return false;
        for (int i = grid.bits.nextSetBit(0); i >= 0; i = grid.bits.nextSetBit(i + 1)) if (!bits.get(i)) return false;
        return true;
    }

    /** Re-illumination requires surviving material near the beam and an actual missing core. */
    public MaterialGrid melt(Vec3 start, Vec3 end, double radius, AABB bounds, MaterialGrid original, long tick) {
        var recent = bore;
        if (recent != null && repeatsBore(start, end, radius, bounds, original))
            return withHeat(heat.touch(recent.footprint, tick));
        var carved = carve(start, end, radius, bounds);
        double cell = Math.max(bounds.getXsize(), Math.max(bounds.getYsize(), bounds.getZsize())) / SIZE;
        if (carved == this && (count == original.count || !touchesBeam(start, end, radius + cell, bounds)
                || !original.touchesBeam(start, end, radius, bounds))) return this;
        double thermalRadius = radius + 2.5 * cell;
        var axis = bounds == UNIT ? axisBore(start, end, radius) : null;
        var footprint = axis == null ? FULL.subtract(FULL.carve(start, end, thermalRadius, bounds))
                : axisMask(new AxisBore(axis.axis, axis.u, axis.v, thermalRadius));
        var result = carved.withHeat(heat.touch(footprint, tick));
        // Only cache a repeat if the surviving rim can actually be reheated.
        if (!result.bits.isEmpty() && (carved == this || result.touchesBeam(start, end, radius + cell, bounds)))
            result.bore = new Bore(start, end, radius, bounds, original, footprint, axis);
        return result;
    }

    /** Assign clothing or mesh overhang to the nearest occupied rig cell (six-face distance). */
    public MaterialGrid skinMask(MaterialGrid retained) {
        if (count == VOLUME || count == 0) return retained;
        var visited = (BitSet)bits.clone();
        var result = (BitSet)retained.bits.clone();
        int[] queue = new int[VOLUME];
        int end = 0;
        for (int at = bits.nextSetBit(0); at >= 0; at = bits.nextSetBit(at+1)) queue[end++] = at;
        for (int i = 0; i < end; i++) {
            int at = queue[i];
            for (var side : FACES) {
                int x = (at & 15) + side.getStepX(), y = ((at >> 4) & 15) + side.getStepY(), z = (at >> 8) + side.getStepZ();
                if ((x|y|z) < 0 || Math.max(x, Math.max(y,z)) >= SIZE) continue;
                int next = x | y << 4 | z << 8;
                if (visited.get(next)) continue;
                visited.set(next);
                result.set(next, result.get(at));
                queue[end++] = next;
            }
        }
        return new MaterialGrid(result);
    }

    /** A solid box in grid coordinates, with an exclusive upper bound. */
    public static MaterialGrid box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (minX < 0 || minY < 0 || minZ < 0 || maxX > SIZE || maxY > SIZE || maxZ > SIZE
                || maxX < minX || maxY < minY || maxZ < minZ) throw new IllegalArgumentException("Invalid grid box");
        var cells = new BitSet(VOLUME);
        for (int z = minZ; z < maxZ; z++) for (int y = minY; y < maxY; y++) {
            int row = (z * SIZE + y) * SIZE;
            cells.set(row + minX, row + maxX);
        }
        return new MaterialGrid(cells);
    }

    public boolean solid(int x, int y, int z) {
        return (x | y | z) >= 0 && x < SIZE && y < SIZE && z < SIZE && bits.get(x | y << 4 | z << 8);
    }

    /** Imports a vanilla collision shape whose boxes lie exactly on the local grid. */
    public static MaterialGrid fromAlignedShape(VoxelShape shape) {
        var result = EMPTY;
        for (var bounds : shape.toAabbs()) {
            result = result.union(box(edge(bounds.minX), edge(bounds.minY), edge(bounds.minZ),
                    edge(bounds.maxX), edge(bounds.maxY), edge(bounds.maxZ)));
        }
        return result;
    }

    private static int edge(double value) {
        double scaled = value * SIZE;
        int rounded = (int)Math.round(scaled);
        if (!Double.isFinite(scaled) || Math.abs(scaled - rounded) > 1e-7)
            throw new IllegalArgumentException("Shape does not align to the material grid");
        return rounded;
    }

    public MaterialGrid union(MaterialGrid other) {
        if (bits == other.bits) return this;
        if (other.count == 0) return this;
        if (count == 0) return other;
        var next = (BitSet) bits.clone();
        next.or(other.bits);
        return new MaterialGrid(next);
    }

    public MaterialGrid subtract(MaterialGrid other) {
        var next = (BitSet) bits.clone();
        next.andNot(other.bits);
        return new MaterialGrid(next);
    }

    /** Removes the finite beam capsule in the same coordinate frame as bounds. */
    public MaterialGrid carve(Vec3 start, Vec3 end, double radius, AABB bounds) {
        return scanBeam(start, end, radius, bounds, false);
    }

    public boolean touchesBeam(Vec3 start, Vec3 end, double radius, AABB bounds) {
        return scanBeam(start, end, radius, bounds, true) != this;
    }

    private MaterialGrid scanBeam(Vec3 start, Vec3 end, double radius, AABB bounds, boolean firstOnly) {
        if (!Double.isFinite(radius) || radius <= 0 || count == 0) return this;
        if (bounds == UNIT) {
            var key = axisBore(start, end, radius);
            if (key != null) {
                var mask = axisMask(key);
                if (!bits.intersects(mask.bits)) return this;
                return firstOnly ? EMPTY : subtract(mask);
            }
        }
        var step = end.subtract(start);
        double length = step.lengthSqr();
        double dx = bounds.getXsize() / SIZE, dy = bounds.getYsize() / SIZE, dz = bounds.getZsize() / SIZE;
        BitSet next = null;
        for (int z = 0; z < SIZE; z++) {
            double pz = bounds.minZ + (z + .5) * dz - start.z;
            if (pz < Math.min(0, step.z) - radius || pz > Math.max(0, step.z) + radius) continue;
            double loZ = 0, hiZ = 1;
            if (step.z != 0) {
                double a = (pz - radius) / step.z, b = (pz + radius) / step.z;
                var axisEntry = Math.min(a, b);
                var axisExit = Math.max(a, b);
                loZ = Math.max(0, axisEntry);
                hiZ = Math.min(1, axisExit);
            }
            for (int y = 0; y < SIZE; y++) {
                double py = bounds.minY + (y + .5) * dy - start.y;
                if (py < Math.min(0, step.y) - radius || py > Math.max(0, step.y) + radius) continue;
                double lo = loZ, hi = hiZ;
                if (step.y != 0) {
                    double a = (py - radius) / step.y, b = (py + radius) / step.y;
                    var axisEntry = Math.min(a, b);
                    var axisExit = Math.max(a, b);
                    lo = Math.max(lo, axisEntry);
                    hi = Math.min(hi, axisExit);
                    if (lo > hi + 1e-12) continue;
                }
                // Clip this occupied row to the capsule envelope before the exact distance test.
                double a = start.x + step.x * lo, b = start.x + step.x * hi;
                int first = Math.clamp((int)Math.floor((Math.min(a,b) - radius - bounds.minX) / dx), 0, SIZE);
                int last = Math.clamp((int)Math.ceil((Math.max(a,b) + radius - bounds.minX) / dx), 0, SIZE);
                int row = z << 8 | y << 4;
                for (int at = bits.nextSetBit(row + first); at >= 0 && at < row + last; at = bits.nextSetBit(at+1)) {
                    int x = at & 15;
                    double px = bounds.minX + (x + .5) * dx - start.x;
                    double t = length == 0 ? 0 : Math.clamp((px * step.x + py * step.y + pz * step.z) / length, 0, 1);
                    double sx = px - t * step.x, sy = py - t * step.y, sz = pz - t * step.z;
                    if (sx * sx + sy * sy + sz * sz > radius * radius) continue;
                    if (firstOnly) return EMPTY;
                    if (next == null) next = (BitSet) bits.clone();
                    next.clear(at);
                }
            }
        }
        return next == null ? this : new MaterialGrid(next);
    }

    // A 16-cell row has at most eight disjoint runs. Each run is enqueued exactly once.
    private static final ThreadLocal<int[]> COMPONENT_QUEUE = ThreadLocal.withInitial(() -> new int[VOLUME / 2]);

    public List<MaterialGrid> components() {
        var known = components;
        if (known != null) return known;
        if (count == VOLUME) return components = List.of(this);
        var remaining = (BitSet) bits.clone();
        var parts = new ArrayList<MaterialGrid>();
        int[] queue = COMPONENT_QUEUE.get();
        for (int seed; (seed = remaining.nextSetBit(0)) >= 0;) {
            var part = new BitSet();
            int end = takeRun(remaining, part, queue, 0, seed);
            for (int i = 0; i < end; i++) {
                int first = queue[i] >>> 4, last = (first & ~15) + (queue[i] & 15);
                int y = first >> 4 & 15, z = first >> 8;
                if (y > 0) end = visitRow(remaining,part,queue,end,first-16,last-16);
                if (y < 15) end = visitRow(remaining,part,queue,end,first+16,last+16);
                if (z > 0) end = visitRow(remaining,part,queue,end,first-256,last-256);
                if (z < 15) end = visitRow(remaining,part,queue,end,first+256,last+256);
            }
            if (parts.isEmpty() && remaining.isEmpty()) return components = List.of(this);
            parts.add(new MaterialGrid(part));
        }
        return components = List.copyOf(parts);
    }

    // Flood contiguous X runs. Each run enters the queue once, including on thin or hollow parts.
    private static int takeRun(BitSet remaining, BitSet part, int[] queue, int end, int seed) {
        int row = seed & ~15;
        int first = Math.max(row, remaining.previousClearBit(seed) + 1);
        int limit = Math.min(row + SIZE, remaining.nextClearBit(seed));
        remaining.clear(first, limit);
        part.set(first, limit);
        queue[end] = first << 4 | (limit-1 & 15);
        return end + 1;
    }

    private static int visitRow(BitSet remaining, BitSet part, int[] queue, int end, int first, int last) {
        for (int pos = remaining.nextSetBit(first); pos >= 0 && pos <= last; pos = remaining.nextSetBit(pos))
            end = takeRun(remaining, part, queue, end, pos);
        return end;
    }

    private static final Direction[] FACES = Direction.values();

    public enum Finish { ORIGINAL, CHARRED, MOLTEN }

    public record Face(Direction normal, Vec3 a, Vec3 b, Vec3 c, Vec3 d, Finish finish) {
        public Face(Direction normal, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
            this(normal, a, b, c, d, Finish.ORIGINAL);
        }
        public List<Vec3> vertices() { return List.of(a, b, c, d); }
    }

    /** Retained cells sharing a face with the supplied material. */
    public MaterialGrid bordering(MaterialGrid other) {
        var border = new BitSet(VOLUME);
        for (int at = bits.nextSetBit(0); at >= 0; at = bits.nextSetBit(at + 1)) {
            int x = at & 15, y = at >> 4 & 15, z = at >> 8;
            for (var side : FACES) {
                if (other.solid(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ())) {
                    border.set(at);
                    break;
                }
            }
        }
        return new MaterialGrid(border);
    }

    private static Vec3 point(int axis, int uAxis, int depth, int u, int v) {
        int vAxis = 3 - axis - uAxis;
        return new Vec3((axis == 0 ? depth : uAxis == 0 ? u : v) / 16.,
                (axis == 1 ? depth : uAxis == 1 ? u : v) / 16., (axis == 2 ? depth : vAxis == 2 ? v : u) / 16.);
    }

    /** Greedy exposed rectangles, shared by terrain, animated parts and detached bodies. */
    public List<Face> faces() {
        var known = faces;
        if (known != null) return known;
        return faces = buildFaces(EMPTY, EMPTY);
    }

    public List<Face> thermalFaces(MaterialGrid original) {
        if (count == original.count && bits.equals(original.bits)) return faces();
        var cached = thermalMesh;
        if (cached != null && cached.original == original) return cached.faces;
        var missing = original.subtract(this);
        var result = buildFaces(missing, bordering(missing));
        thermalMesh = new ThermalMesh(original, result);
        return result;
    }

    private List<Face> buildFaces(MaterialGrid missing, MaterialGrid border) {
        var output = new ArrayList<Face>();
        for (var dir : FACES) {
            int axis = dir.getAxis().ordinal();
            boolean positive = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            int uAxis = (axis + (positive ? 1 : 2)) % 3;
            int[][] bands = new int[3][SIZE];
            for (int k = 0; k < SIZE; k++) {
                for (var rows : bands) Arrays.fill(rows, 0);
                for (int v = 0; v < SIZE; v++) for (int u = 0; u < SIZE; u++) {
                    int x = axis == 0 ? k : uAxis == 0 ? u : v;
                    int y = axis == 1 ? k : uAxis == 1 ? u : v;
                    int z = axis == 2 ? k : uAxis == 2 ? u : v;
                    int nx = x + dir.getStepX(), ny = y + dir.getStepY(), nz = z + dir.getStepZ();
                    if (!solid(x, y, z) || solid(nx, ny, nz)) continue;
                    var finish = missing.solid(nx, ny, nz) ? Finish.MOLTEN
                            : border.solid(x, y, z) ? Finish.CHARRED : Finish.ORIGINAL;
                    bands[finish.ordinal()][v] |= 1 << u;
                }
                int plane = positive ? k + 1 : k;
                for (var finish : FINISHES) {
                    appendRectangles(output, bands[finish.ordinal()], dir, axis, uAxis, plane, finish);
                }
            }
        }
        return List.copyOf(output);
    }

    private static final Finish[] FINISHES = Finish.values();

    private static void appendRectangles(List<Face> output, int[] rows, Direction dir, int axis,
                                         int uAxis, int plane, Finish finish) {
        for (int v = 0; v < SIZE; v++) while (rows[v] != 0) {
            int u = Integer.numberOfTrailingZeros(rows[v]);
            int w = Integer.numberOfTrailingZeros(~(rows[v] >>> u));
            int mask = ((1 << w) - 1) << u, h = 1;
            while (v+h < SIZE && (rows[v+h] & mask) == mask) h++;
            for (int j = v; j < v+h; j++) rows[j] &= ~mask;
            output.add(new Face(dir, point(axis,uAxis,plane,u,v), point(axis,uAxis,plane,u+w,v),
                    point(axis,uAxis,plane,u+w,v+h), point(axis,uAxis,plane,u,v+h), finish));
        }
    }

    public boolean touches(MaterialGrid other, Direction face) {
        if (count == VOLUME && other.count == VOLUME) return true;
        if (count == 0 || other.count == 0) return false;
        for (int a = 0; a < SIZE; a++) for (int b = 0; b < SIZE; b++) {
            int edge = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 15 : 0;
            int x = face.getAxis() == Direction.Axis.X ? edge : a;
            int y = face.getAxis() == Direction.Axis.Y ? edge : face.getAxis() == Direction.Axis.X ? a : b;
            int z = face.getAxis() == Direction.Axis.Z ? edge : b;
            if (solid(x, y, z) && other.solid(x - face.getStepX() * 15, y - face.getStepY() * 15,
                    z - face.getStepZ() * 15)) return true;
        }
        return false;
    }

    public VoxelShape shape() {
        var cached = shape;
        if (cached != null) return cached;
        if (count == 0) return Shapes.empty();
        if (count == VOLUME) return Shapes.block();
        var voxels = new BitSetDiscreteVoxelShape(SIZE, SIZE, SIZE);
        for (int i = bits.nextSetBit(0); i >= 0; i = bits.nextSetBit(i+1))
            voxels.fill(i & 15, i >> 4 & 15, i >> 8);
        return shape = new CubeVoxelShape(voxels);
    }

    /** Minkowski expansion of each occupied box for a projectile with finite half extents. */
    public VoxelShape sweptShape(Vec3 radius) {
        if (radius.equals(Vec3.ZERO)) return shape();
        var cached = sweep;
        if (cached != null && cached.radius.equals(radius)) return cached.shape;
        var result = Shapes.empty();
        for (var box : shape().toAabbs()) {
            result = Shapes.joinUnoptimized(result, Shapes.create(box.inflate(radius.x, radius.y, radius.z)),
                    BooleanOp.OR);
        }
        sweep = new Sweep(radius, result);
        return result;
    }

    /** The block DDA visits one cell at a time. Keep entry hits on the owning block's surface. */
    public VoxelShape sweptBlockShape(Vec3 radius) {
        var cached = blockSweep;
        if (cached != null && cached.radius.equals(radius)) return cached.shape;
        var clipped = Shapes.joinUnoptimized(sweptShape(radius), Shapes.block(), BooleanOp.AND);
        blockSweep = new Sweep(radius, clipped);
        return clipped;
    }
}
