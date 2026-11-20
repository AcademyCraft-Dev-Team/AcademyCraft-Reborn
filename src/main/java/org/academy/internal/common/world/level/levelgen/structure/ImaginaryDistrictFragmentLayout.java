package org.academy.internal.common.world.level.levelgen.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.List;

/** A reproducible layout in coordinates relative to the north-west corner of the start chunk. */
final class ImaginaryDistrictFragmentLayout {
    static final int CORE_SIZE = 16;
    static final int FRINGE = 8;
    static final int MAX_CLEARANCE = 9;
    static final int MAX_POOL_DEPTH = 2;

    private final long seed;
    private final List<Pool> pools;

    ImaginaryDistrictFragmentLayout(long seed) {
        this.seed = seed;
        var random = RandomSource.create(seed);
        var centers = List.of(new PoolCenter(4, 4), new PoolCenter(11, 11),
                new PoolCenter(4, 11), new PoolCenter(11, 4));
        int count = random.nextInt(2, centers.size() + 1);
        var generated = new ArrayList<Pool>(count);
        for (int i = 0; i < count; i++) {
            var center = centers.get(i);
            generated.add(new Pool(center.x() + random.nextInt(-1, 2), center.z() + random.nextInt(-1, 2),
                    random.nextInt(2, 4), random.nextInt(2, 4)));
        }
        pools = List.copyOf(generated);
    }

    static BoundingBox bounds(BlockPos origin) {
        return new BoundingBox(origin.getX() - FRINGE, origin.getY() - MAX_POOL_DEPTH, origin.getZ() - FRINGE,
                origin.getX() + CORE_SIZE - 1 + FRINGE, origin.getY() + MAX_CLEARANCE,
                origin.getZ() + CORE_SIZE - 1 + FRINGE);
    }

    boolean includes(int x, int z) {
        int dx = distanceOutsideCore(x);
        int dz = distanceOutsideCore(z);
        if (dx == 0 && dz == 0) return true;
        if (dz == 0) return dx <= 4 + sample(x < 0 ? 1 : 2, z / 3, 5);
        if (dx == 0) return dz <= 4 + sample(z < 0 ? 3 : 4, x / 3, 5);
        return dx * dx + dz * dz <= 16;
    }

    int clearance(int x, int z) {
        if (distanceOutsideCore(x) == 0 && distanceOutsideCore(z) == 0) {
            return 7 + sample(Math.floorDiv(x, 3), Math.floorDiv(z, 3), 3);
        }
        return 4 + sample(Math.floorDiv(x, 3), Math.floorDiv(z, 3), 4);
    }

    int poolDepth(int x, int z) {
        if (x < 2 || x > 13 || z < 2 || z > 13 || (x >= 6 && x <= 9) || (z >= 6 && z <= 9)) return 0;
        for (var pool : pools) {
            int dx = x - pool.x();
            int dz = z - pool.z();
            if (dx == 0 && dz == 0) return 2;
            double distance = (double) (dx * dx) / (pool.radiusX() * pool.radiusX())
                    + (double) (dz * dz) / (pool.radiusZ() * pool.radiusZ());
            if (distance <= 0.8 + sample(x, z, 5) * 0.1) return 1;
        }
        return 0;
    }

    int ruinHeight(int x, int z) {
        if (x == 8 || z == 8) return 0;
        boolean wall = (x == 1 && z >= 2 && z <= 6) || (z == 1 && x >= 2 && x <= 5)
                || (x == 14 && z >= 10 && z <= 13) || (z == 14 && x >= 11 && x <= 14)
                || (x == -2 && z >= 3 && z <= 6) || (z == 17 && x >= 11 && x <= 14);
        if (!wall) return 0;
        int damage = sample(x + 73, z + 121, 6);
        return damage <= 1 ? 0 : Math.min(damage, clearance(x, z) - 1);
    }

    private static int distanceOutsideCore(int n) {
        return Math.max(0, Math.max(-n, n - (CORE_SIZE - 1)));
    }

    private int sample(int x, int z, int bound) {
        long hash = seed ^ (x * 341873128712L) ^ (z * 132897987541L);
        hash = (hash ^ (hash >>> 30)) * 0xBF58476D1CE4E5B9L;
        hash = (hash ^ (hash >>> 27)) * 0x94D049BB133111EBL;
        return (int) Long.remainderUnsigned(hash ^ (hash >>> 31), bound);
    }

    private record PoolCenter(int x, int z) {
    }

    private record Pool(int x, int z, int radiusX, int radiusZ) {
    }
}
