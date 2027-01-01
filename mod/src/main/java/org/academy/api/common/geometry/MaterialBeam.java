package org.academy.api.common.geometry;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.BitSet;

import static org.academy.api.common.geometry.MaterialGrid.SIZE;

record MaterialBeam(Vec3 start, Vec3 end, double radius, AABB bounds) {
    boolean intersects(BitSet cells) {
        return scan(radius, cells, false, (at, distance) -> true);
    }

    BitSet carve(BitSet cells) {
        var cut = new Cut(cells);
        scan(radius, cells, false, (at, distance) -> {
            cut.remove(at);
            return false;
        });
        return cut.remaining;
    }

    Impact melt(BitSet cells, BitSet original, double cellSize) {
        var cut = new Cut(cells);
        var footprint = new BitSet(MaterialGrid.VOLUME);
        double contact = radius + cellSize;
        class Melt implements Hit {
            boolean hitOriginal;
            boolean nearRemaining;

            @Override
            public boolean accept(int at, double distance) {
                footprint.set(at);
                if (distance <= radius * radius) {
                    if (cells.get(at)) cut.remove(at);
                    hitOriginal |= original.get(at);
                } else if (distance <= contact * contact && cells.get(at)) nearRemaining = true;
                return false;
            }
        }
        var melt = new Melt();
        scan(radius + 2.5 * cellSize, cells, true, melt);
        return new Impact(cut.remaining, footprint, melt.hitOriginal, melt.nearRemaining);
    }

    private boolean scan(double radius, BitSet cells, boolean dense, Hit hit) {
        var step = end.subtract(start);
        double length = step.lengthSqr();
        double dx = bounds.getXsize() / SIZE, dy = bounds.getYsize() / SIZE, dz = bounds.getZsize() / SIZE;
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

                double a = start.x + step.x * lo, b = start.x + step.x * hi;
                int first = Math.clamp((int) Math.floor((Math.min(a, b) - radius - bounds.minX) / dx), 0, SIZE);
                int last = Math.clamp((int) Math.ceil((Math.max(a, b) + radius - bounds.minX) / dx), 0, SIZE);
                int row = z << 8 | y << 4;
                for (int at = dense ? row + first : cells.nextSetBit(row + first); at >= 0 && at < row + last;
                     at = dense ? at + 1 : cells.nextSetBit(at + 1)) {
                    int x = at & 15;
                    double px = bounds.minX + (x + .5) * dx - start.x;
                    double t = length == 0 ? 0 : Math.clamp((px * step.x + py * step.y + pz * step.z) / length, 0, 1);
                    double sx = px - t * step.x, sy = py - t * step.y, sz = pz - t * step.z;
                    double distance = sx * sx + sy * sy + sz * sz;
                    if (distance <= radius * radius && hit.accept(at, distance)) return true;
                }
            }
        }
        return false;
    }

    private interface Hit {
        boolean accept(int index, double distanceSquared);
    }

    private static final class Cut {
        private final BitSet cells;
        private BitSet remaining;

        Cut(BitSet cells) {
            this.cells = cells;
            remaining = cells;
        }

        void remove(int at) {
            if (remaining == cells) remaining = (BitSet) cells.clone();
            remaining.clear(at);
        }
    }

    record Impact(BitSet remaining, BitSet footprint, boolean hitOriginal, boolean nearRemaining) {
    }
}
