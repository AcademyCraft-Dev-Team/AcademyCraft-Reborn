package org.academy.api.common.geometry;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;
import org.jspecify.annotations.Nullable;

import java.util.*;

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
    private static final ThreadLocal<LinkedHashMap<AxisBore, MaterialGrid>> AXIS_MASKS =
            ThreadLocal.withInitial(LinkedHashMap::new);
    private static final ThreadLocal<int[]> COMPONENT_QUEUE = ThreadLocal.withInitial(() -> new int[VOLUME / 2]);
    private static final Direction[] FACES = Direction.values();

    static {
        var filled = new BitSet(VOLUME);
        filled.set(0, VOLUME);
        FULL = new MaterialGrid(filled);
    }

    private final BitSet bits;
    private final int count;
    private final MaterialHeat heat;
    private volatile @Nullable VoxelShape shape;
    private volatile @Nullable List<Face> faces;
    private volatile @Nullable ThermalMesh thermalMesh;
    private volatile @Nullable List<MaterialGrid> components;
    private volatile @Nullable Sweep sweep;
    private volatile @Nullable Sweep blockSweep;
    private volatile @Nullable Bore bore;

    private MaterialGrid(BitSet bits) {
        this(bits, MaterialHeat.COLD);
    }

    private MaterialGrid(BitSet bits, MaterialHeat heat) {
        this.bits = bits;
        this.heat = heat;
        count = bits.cardinality();
    }

    private static @Nullable AxisBore axisBore(Vec3 start, Vec3 end, double radius) {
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
        for (int j = 0; j < SIZE; j++)
            for (int i = 0; i < SIZE; i++) {
                double du = (i + .5) / SIZE - key.u, dv = (j + .5) / SIZE - key.v;
                if (du * du + dv * dv > key.radius * key.radius) continue;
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

    private static boolean validBeam(Vec3 start, Vec3 end, double radius, AABB bounds) {
        if (!(radius > 0) || !Double.isFinite(radius * radius) || !Double.isFinite(start.distanceToSqr(end)))
            return false;
        if (bounds == UNIT) return true;
        double dx = bounds.getXsize(), dy = bounds.getYsize(), dz = bounds.getZsize();
        return dx > 0 && dy > 0 && dz > 0 && Double.isFinite(dx + dy + dz);
    }

    public static MaterialGrid box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (minX < 0 || minY < 0 || minZ < 0 || maxX > SIZE || maxY > SIZE || maxZ > SIZE
                || maxX < minX || maxY < minY || maxZ < minZ) throw new IllegalArgumentException("Invalid grid box");
        var cells = new BitSet(VOLUME);
        for (int z = minZ; z < maxZ; z++)
            for (int y = minY; y < maxY; y++) {
                int row = (z * SIZE + y) * SIZE;
                cells.set(row + minX, row + maxX);
            }
        return new MaterialGrid(cells);
    }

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
        int rounded = (int) Math.round(scaled);
        if (!Double.isFinite(scaled) || Math.abs(scaled - rounded) > 1e-7)
            throw new IllegalArgumentException("Shape does not align to the material grid");
        return rounded;
    }

    private static int takeRun(BitSet remaining, BitSet part, int[] queue, int end, int seed) {
        int row = seed & ~15;
        int first = Math.max(row, remaining.previousClearBit(seed) + 1);
        int limit = Math.min(row + SIZE, remaining.nextClearBit(seed));
        remaining.clear(first, limit);
        part.set(first, limit);
        queue[end] = first << 4 | (limit - 1 & 15);
        return end + 1;
    }

    private static int visitRow(BitSet remaining, BitSet part, int[] queue, int end, int first, int last) {
        for (int pos = remaining.nextSetBit(first); pos >= 0 && pos <= last; pos = remaining.nextSetBit(pos))
            end = takeRun(remaining, part, queue, end, pos);
        return end;
    }

    public int count() {
        return count;
    }

    public MaterialHeat heat() {
        return heat;
    }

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

    public boolean sameOccupancy(MaterialGrid grid) {
        return bits == grid.bits || bits.equals(grid.bits);
    }

    public MaterialGrid rotate(Rotation rotation) {
        if (rotation == Rotation.NONE || this == EMPTY || this == FULL) return this;
        var rotated = new BitSet(VOLUME);
        for (int at = bits.nextSetBit(0); at >= 0; at = bits.nextSetBit(at + 1)) {
            int x = at & 15, z = at >> 8;
            int offset = switch (rotation) {
                case CLOCKWISE_90 -> (15 - z) | (x << 8);
                case CLOCKWISE_180 -> (15 - x) | ((15 - z) << 8);
                case COUNTERCLOCKWISE_90 -> z | ((15 - x) << 8);
                case NONE -> at;
            };
            rotated.set(offset | (at & 240));
        }
        var temperature = heat.patches().isEmpty() ? MaterialHeat.COLD : new MaterialHeat(heat.patches().stream()
                .map(patch -> new MaterialHeat.Patch(patch.tick(), patch.cells().rotate(rotation))).toList());
        return new MaterialGrid(rotated, temperature);
    }

    public boolean repeatsBore(Vec3 start, Vec3 end, double radius, AABB bounds, MaterialGrid original) {
        var recent = bore;
        return recent != null && validBeam(start, end, radius, bounds) && recent.matches(start, end, radius, bounds, original);
    }

    boolean containsAll(MaterialGrid grid) {
        if (count == grid.count) return sameOccupancy(grid);
        if (count < grid.count) return false;
        for (int i = grid.bits.nextSetBit(0); i >= 0; i = grid.bits.nextSetBit(i + 1)) if (!bits.get(i)) return false;
        return true;
    }

    public MaterialGrid melt(Vec3 start, Vec3 end, double radius, AABB bounds, MaterialGrid original, long tick) {
        if (count == 0 || !validBeam(start, end, radius, bounds)) return this;
        var recent = bore;
        if (recent != null && recent.matches(start, end, radius, bounds, original))
            return withHeat(heat.touch(recent.footprint, tick));
        double cell = Math.max(bounds.getXsize(), Math.max(bounds.getYsize(), bounds.getZsize())) / SIZE;
        var axis = bounds == UNIT ? axisBore(start, end, radius) : null;
        MaterialGrid carved, footprint;
        boolean near;
        if (axis == null) {
            var beam = new MaterialBeam(start, end, radius, bounds);
            if (count == original.count && !beam.intersects(bits)) return this;
            var impact = beam.melt(bits, original.bits, cell);
            if (impact.remaining() == bits && (!impact.nearRemaining() || !impact.hitOriginal())) return this;
            carved = impact.remaining() == bits ? this : new MaterialGrid(impact.remaining());
            footprint = new MaterialGrid(impact.footprint());
            near = impact.nearRemaining();
        } else {
            var mask = axisMask(axis);
            carved = bits.intersects(mask.bits) ? subtract(mask) : this;
            if (carved == this && (count == original.count || !original.bits.intersects(mask.bits))) return this;
            var contact = axisMask(new AxisBore(axis.axis, axis.u, axis.v, radius + cell));
            near = carved.bits.intersects(contact.bits);
            if (carved == this && !near) return this;
            footprint = axisMask(new AxisBore(axis.axis, axis.u, axis.v, radius + 2.5 * cell));
        }
        var result = carved.withHeat(heat.touch(footprint, tick));
        if (near) result.bore = new Bore(start, end, radius, bounds, original, footprint, axis);
        return result;
    }

    public MaterialGrid skinMask(MaterialGrid retained) {
        if (count == VOLUME || count == 0) return retained;
        var visited = (BitSet) bits.clone();
        var result = (BitSet) retained.bits.clone();
        int[] queue = new int[VOLUME];
        int end = 0;
        for (int at = bits.nextSetBit(0); at >= 0; at = bits.nextSetBit(at + 1)) queue[end++] = at;
        for (int i = 0; i < end; i++) {
            int at = queue[i];
            for (var side : FACES) {
                int x = (at & 15) + side.getStepX(), y = ((at >> 4) & 15) + side.getStepY(), z = (at >> 8) + side.getStepZ();
                if ((x | y | z) < 0 || Math.max(x, Math.max(y, z)) >= SIZE) continue;
                int next = x | y << 4 | z << 8;
                if (visited.get(next)) continue;
                visited.set(next);
                result.set(next, result.get(at));
                queue[end++] = next;
            }
        }
        return new MaterialGrid(result);
    }

    public boolean solid(int x, int y, int z) {
        return (x | y | z) >= 0 && x < SIZE && y < SIZE && z < SIZE && bits.get(x | y << 4 | z << 8);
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

    public MaterialGrid carve(Vec3 start, Vec3 end, double radius, AABB bounds) {
        if (count == 0 || !validBeam(start, end, radius, bounds)) return this;
        return scanBeam(start, end, radius, bounds, false);
    }

    public boolean touchesBeam(Vec3 start, Vec3 end, double radius, AABB bounds) {
        return count != 0 && validBeam(start, end, radius, bounds) && scanBeam(start, end, radius, bounds, true) != this;
    }

    private MaterialGrid scanBeam(Vec3 start, Vec3 end, double radius, AABB bounds, boolean firstOnly) {
        if (bounds == UNIT) {
            var key = axisBore(start, end, radius);
            if (key != null) {
                var mask = axisMask(key);
                if (!bits.intersects(mask.bits)) return this;
                return firstOnly ? EMPTY : subtract(mask);
            }
        }
        var beam = new MaterialBeam(start, end, radius, bounds);
        if (firstOnly) return beam.intersects(bits) ? EMPTY : this;
        var remaining = beam.carve(bits);
        return remaining == bits ? this : new MaterialGrid(remaining);
    }

    public List<MaterialGrid> components() {
        var known = components;
        if (known != null) return known;
        if (count == VOLUME) return components = List.of(this);
        var remaining = (BitSet) bits.clone();
        var parts = new ArrayList<MaterialGrid>();
        int[] queue = COMPONENT_QUEUE.get();
        for (int seed; (seed = remaining.nextSetBit(0)) >= 0; ) {
            var part = new BitSet();
            int end = takeRun(remaining, part, queue, 0, seed);
            for (int i = 0; i < end; i++) {
                int first = queue[i] >>> 4, last = (first & ~15) + (queue[i] & 15);
                int y = first >> 4 & 15, z = first >> 8;
                if (y > 0) end = visitRow(remaining, part, queue, end, first - 16, last - 16);
                if (y < 15) end = visitRow(remaining, part, queue, end, first + 16, last + 16);
                if (z > 0) end = visitRow(remaining, part, queue, end, first - 256, last - 256);
                if (z < 15) end = visitRow(remaining, part, queue, end, first + 256, last + 256);
            }
            if (parts.isEmpty() && remaining.isEmpty()) return components = List.of(this);
            parts.add(new MaterialGrid(part));
        }
        return components = List.copyOf(parts);
    }

    public MaterialGrid bordering(MaterialGrid other) {
        if (count == 0 || other.count == 0) return EMPTY;
        return new MaterialGrid(MaterialMesher.bordering(bits, other.bits));
    }

    public List<Face> faces() {
        var known = faces;
        if (known != null) return known;
        return faces = MaterialMesher.mesh(bits, bits);
    }

    public List<Face> thermalFaces(MaterialGrid original) {
        if (count == original.count && bits.equals(original.bits)) return faces();
        var cached = thermalMesh;
        if (cached != null && cached.original == original) return cached.faces;
        var result = MaterialMesher.mesh(bits, original.bits);
        thermalMesh = new ThermalMesh(original, result);
        return result;
    }

    public boolean touches(MaterialGrid other, Direction face) {
        if (count == VOLUME && other.count == VOLUME) return true;
        if (count == 0 || other.count == 0) return false;
        for (int a = 0; a < SIZE; a++)
            for (int b = 0; b < SIZE; b++) {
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
        for (int i = bits.nextSetBit(0); i >= 0; i = bits.nextSetBit(i + 1))
            voxels.fill(i & 15, i >> 4 & 15, i >> 8);
        return shape = new CubeVoxelShape(voxels);
    }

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

    public VoxelShape sweptBlockShape(Vec3 radius) {
        var cached = blockSweep;
        if (cached != null && cached.radius.equals(radius)) return cached.shape;
        var clipped = Shapes.joinUnoptimized(sweptShape(radius), Shapes.block(), BooleanOp.AND);
        blockSweep = new Sweep(radius, clipped);
        return clipped;
    }

    public enum Finish {ORIGINAL, CHARRED, MOLTEN}

    private record ThermalMesh(MaterialGrid original, List<Face> faces) {
    }

    private record Sweep(Vec3 radius, VoxelShape shape) {
    }

    private record Bore(Vec3 start, Vec3 end, double radius, AABB bounds, MaterialGrid original, MaterialGrid footprint,
                        @Nullable AxisBore axis) {
        boolean matches(Vec3 from, Vec3 to, double r, AABB box, MaterialGrid model) {
            return original == model && radius == r && bounds.equals(box)
                    && (start.equals(from) && end.equals(to) || axis != null && axis.equals(axisBore(from, to, r)));
        }
    }

    private record AxisBore(int axis, double u, double v, double radius) {
    }

    public record Face(Direction normal, Vec3 a, Vec3 b, Vec3 c, Vec3 d, Finish finish) {
        public Face(Direction normal, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
            this(normal, a, b, c, d, Finish.ORIGINAL);
        }

        public List<Vec3> vertices() {
            return List.of(a, b, c, d);
        }
    }
}
