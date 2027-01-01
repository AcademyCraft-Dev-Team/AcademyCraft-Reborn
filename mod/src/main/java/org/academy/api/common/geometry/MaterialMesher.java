package org.academy.api.common.geometry;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.geometry.MaterialGrid.Face;
import org.academy.api.common.geometry.MaterialGrid.Finish;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import static org.academy.api.common.geometry.MaterialGrid.SIZE;

final class MaterialMesher {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Finish[] FINISHES = Finish.values();
    private static final int STRIDE = SIZE + 2;
    private static final int PLANE = FINISHES.length * SIZE;
    private static final ThreadLocal<MaterialMesher> LOCAL = ThreadLocal.withInitial(MaterialMesher::new);

    private final int[] solid = new int[STRIDE * STRIDE];
    private final int[] missing = new int[STRIDE * STRIDE];
    private final int[][] bands = new int[DIRECTIONS.length][SIZE * PLANE];

    private MaterialMesher() {
    }

    private static int row(int y, int z) {
        return (z + 1) * STRIDE + y + 1;
    }

    private static void unpack(BitSet bits, int[] rows) {
        var words = bits.toLongArray();
        for (int z = 0; z < SIZE; z++)
            for (int y = 0; y < SIZE; y += 4) {
                int index = (z * SIZE + y) / 4;
                long word = index < words.length ? words[index] : 0;
                int at = row(y, z);
                for (int i = 0; i < 4; i++, word >>>= SIZE) rows[at + i] = (int) word & 0xffff;
            }
    }

    private static int adjacent(int[] rows, int at) {
        return (rows[at] << 1) | (rows[at] >>> 1) | rows[at - 1] | rows[at + 1]
                | rows[at - STRIDE] | rows[at + STRIDE];
    }

    static BitSet bordering(BitSet cells, BitSet other) {
        var scratch = LOCAL.get();
        unpack(other, scratch.missing);
        var words = cells.toLongArray();
        for (int index = 0; index < words.length; index++) {
            int at = row(index * 4 % SIZE, index * 4 / SIZE);
            long mask = 0;
            for (int i = 0; i < 4; i++) mask |= (adjacent(scratch.missing, at + i) & 0xffffL) << (SIZE * i);
            words[index] &= mask;
        }
        return BitSet.valueOf(words);
    }

    static List<Face> mesh(BitSet cells, BitSet original) {
        if (cells.isEmpty()) return List.of();
        var scratch = LOCAL.get();
        unpack(cells, scratch.solid);
        if (original == cells) Arrays.fill(scratch.missing, 0);
        else {
            unpack(original, scratch.missing);
            for (int i = 0; i < scratch.missing.length; i++) scratch.missing[i] &= ~scratch.solid[i];
        }
        return scratch.build();
    }

    private static void rectangles(List<Face> output, int[] rows, int offset, Direction dir, int depth, Finish finish) {
        for (int v = 0; v < SIZE; v++)
            while (rows[offset + v] != 0) {
                int bits = rows[offset + v];
                int u = Integer.numberOfTrailingZeros(bits);
                int width = Integer.numberOfTrailingZeros(~(bits >>> u));
                int mask = ((1 << width) - 1) << u;
                int end = v + 1;
                while (end < SIZE && (rows[offset + end] & mask) == mask) end++;
                for (int j = v; j < end; j++) rows[offset + j] &= ~mask;
                output.add(new Face(dir, point(dir, depth, u, v), point(dir, depth, u + width, v),
                        point(dir, depth, u + width, end), point(dir, depth, u, end), finish));
            }
    }

    private static Vec3 point(Direction dir, int depth, int u, int v) {
        double d = depth / 16., a = u / 16., b = v / 16.;
        return switch (dir) {
            case DOWN -> new Vec3(a, d, b);
            case UP -> new Vec3(b, d, a);
            case NORTH -> new Vec3(b, a, d);
            case SOUTH -> new Vec3(a, b, d);
            case WEST -> new Vec3(d, b, a);
            case EAST -> new Vec3(d, a, b);
        };
    }

    private List<Face> build() {
        for (var band : bands) Arrays.fill(band, 0);
        for (int z = 0; z < SIZE; z++)
            for (int y = 0; y < SIZE; y++) {
                int at = row(y, z);
                int cells = solid[at];
                if (cells == 0) continue;
                int rim = adjacent(missing, at);
                expose(Direction.DOWN, y, z, cells & ~solid[at - 1], missing[at - 1], rim);
                expose(Direction.UP, y, z, cells & ~solid[at + 1], missing[at + 1], rim);
                expose(Direction.NORTH, y, z, cells & ~solid[at - STRIDE], missing[at - STRIDE], rim);
                expose(Direction.SOUTH, y, z, cells & ~solid[at + STRIDE], missing[at + STRIDE], rim);
                expose(Direction.WEST, y, z, cells & ~(cells << 1), missing[at] << 1, rim);
                expose(Direction.EAST, y, z, cells & ~(cells >>> 1), missing[at] >>> 1, rim);
            }
        var output = new ArrayList<Face>();
        for (var dir : DIRECTIONS) {
            var band = bands[dir.ordinal()];
            for (int k = 0; k < SIZE; k++) {
                int depth = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE ? k + 1 : k;
                for (var finish : FINISHES) {
                    int offset = k * PLANE + finish.ordinal() * SIZE;
                    rectangles(output, band, offset, dir, depth, finish);
                }
            }
        }
        return List.copyOf(output);
    }

    private void expose(Direction dir, int y, int z, int visible, int removed, int rim) {
        if (visible == 0) return;
        store(dir, y, z, visible & ~rim, Finish.ORIGINAL);
        store(dir, y, z, visible & rim & ~removed, Finish.CHARRED);
        store(dir, y, z, visible & removed, Finish.MOLTEN);
    }

    private void store(Direction dir, int y, int z, int mask, Finish finish) {
        if (mask == 0) return;
        var band = bands[dir.ordinal()];
        int base = finish.ordinal() * SIZE;
        switch (dir) {
            case DOWN -> band[base + y * PLANE + z] = mask;
            case SOUTH -> band[base + z * PLANE + y] = mask;
            case UP, NORTH -> {
                int offset = base + (dir == Direction.UP ? y : z) * PLANE;
                int bit = 1 << (dir == Direction.UP ? z : y);
                for (; mask != 0; mask &= mask - 1) band[offset + Integer.numberOfTrailingZeros(mask)] |= bit;
            }
            case WEST, EAST -> {
                int offset = base + (dir == Direction.WEST ? y : z);
                int bit = 1 << (dir == Direction.WEST ? z : y);
                for (; mask != 0; mask &= mask - 1) band[offset + Integer.numberOfTrailingZeros(mask) * PLANE] |= bit;
            }
        }
    }
}
