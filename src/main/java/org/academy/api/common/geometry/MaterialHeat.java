package org.academy.api.common.geometry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Recent local beam footprints, in level game ticks. Old cuts without a timestamp are cold. */
public record MaterialHeat(List<Patch> patches) {
    public static final int HOLD = 5 * 20;
    public static final int LIFETIME = 2 * 60 * 20;
    public static final int INTERVAL = 8;
    private static final int MAX_PATCHES = 32;
    public static final MaterialHeat COLD = new MaterialHeat(List.of());

    public record Patch(long tick, MaterialGrid cells) {}

    public MaterialHeat {
        patches = List.copyOf(patches);
    }

    static Codec<MaterialHeat> codec(Codec<MaterialGrid> occupancy) {
        Codec<Patch> patch = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("tick").forGetter(Patch::tick),
                occupancy.fieldOf("cells").forGetter(Patch::cells)).apply(i, Patch::new));
        return patch.listOf(0, MAX_PATCHES).xmap(MaterialHeat::new, MaterialHeat::patches);
    }

    public MaterialHeat touch(MaterialGrid cells, long tick) {
        if (cells.count() == 0) return this;
        if (patches.size() == 1 && patches.getFirst().cells.sameOccupancy(cells)) {
            return lastTick() == tick ? this : new MaterialHeat(List.of(new Patch(tick, cells)));
        }
        var kept = new ArrayList<Patch>();
        for (var p : patches) {
            if (p.tick > tick || tick - p.tick >= LIFETIME) continue;
            if (p.tick / INTERVAL == tick / INTERVAL) {
                if (p.tick == tick && p.cells.containsAll(cells)) return this;
                cells = cells.union(p.cells);
            } else if (!cells.containsAll(p.cells)) kept.add(p);
        }
        kept.addFirst(new Patch(tick, cells));
        if (kept.size() > MAX_PATCHES) {
            // Combine the closest older samples, keeping the latest contact exact.
            int best = 1;
            for (int i = 2; i + 1 < kept.size(); i++) {
                if (kept.get(i).tick - kept.get(i + 1).tick < kept.get(best).tick - kept.get(best + 1).tick) best = i;
            }
            var newer = kept.remove(best);
            var older = kept.get(best);
            kept.set(best, new Patch(older.tick, older.cells.union(newer.cells)));
        }
        return new MaterialHeat(kept);
    }

    public long lastTick() { return patches.isEmpty() ? -1 : patches.getFirst().tick; }

    public boolean onlyRetimed(MaterialHeat next) {
        if (patches.isEmpty() || patches.size() != next.patches.size()
                || !patches.getFirst().cells.sameOccupancy(next.patches.getFirst().cells)) return false;
        for (int i = 1; i < patches.size(); i++) if (patches.get(i) != next.patches.get(i)) return false;
        return true;
    }

    public MaterialHeat retime(long tick) {
        if (patches.isEmpty()) return this;
        var updated = new ArrayList<>(patches);
        updated.set(0, new Patch(tick, patches.getFirst().cells));
        return new MaterialHeat(updated);
    }

    public float at(Vec3 point, double now) {
        int x = voxel(point.x), y = voxel(point.y), z = voxel(point.z);
        for (var patch : patches) {
            if (now - patch.tick >= LIFETIME) break;
            if (patch.cells.solid(x, y, z)) return intensity(now - patch.tick);
        }
        return 0;
    }

    public static float intensity(double age) {
        double t = Math.clamp((age - HOLD) / (LIFETIME - HOLD), 0, 1);
        return (float)(1 - t * t * (3 - 2 * t));
    }

    private static int voxel(double value) { return Math.clamp((int)Math.floor(value * MaterialGrid.SIZE), 0, 15); }
}
