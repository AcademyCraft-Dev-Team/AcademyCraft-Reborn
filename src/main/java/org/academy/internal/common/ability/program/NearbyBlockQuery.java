package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramVector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BiPredicate;

/** Bounded nearest-neighbor search in loaded, nonempty sections. */
record NearbyBlockQuery(Vec3 center, double radius, ProgramReach.Area area, int limit) {
    static final int SCAN_LIMIT = 65_536;
    private static final Comparator<Hit> ORDER = Comparator.comparingDouble(Hit::distanceSquared)
            .thenComparingInt(Hit::z).thenComparingInt(Hit::y).thenComparingInt(Hit::x);

    List<ProgramFactor> find(ServerLevel level, BiPredicate<BlockPos, BlockState> accepts) {
        return find(level, accepts, new SpatialSelection(-1));
    }

    List<ProgramFactor> find(ServerLevel level, BiPredicate<BlockPos, BlockState> accepts, SpatialSelection selection) {
        int remaining = selection.filtersBlocks() ? SCAN_LIMIT : Integer.MAX_VALUE;
        var hits = new PriorityQueue<>(ORDER.reversed());
        var pos = new BlockPos.MutableBlockPos();
        for (var section : sections(level)) {
            // Keep ties eligible: their position, not chunk traversal order, breaks the tie.
            if (hits.size() == limit && section.nearestSquared() > hits.element().distanceSquared()) break;
            if (selection.mayMatch(section.blocks())) {
                remaining = scan(section, accepts, pos, hits, remaining);
                if (remaining <= 0) break;
            }
        }
        return hits.stream().sorted(ORDER).<ProgramFactor>map(hit -> new ProgramFactor.Vector(
                new ProgramVector(hit.x() + .5, hit.y() + .5, hit.z() + .5))).toList();
    }

    private List<Section> sections(ServerLevel level) {
        var min = BlockPos.containing(center.x - radius, center.y - radius, center.z - radius);
        var max = BlockPos.containing(center.x + radius, center.y + radius, center.z + radius);
        int minY = Math.max(min.getY(), level.getMinY());
        int maxY = Math.min(max.getY(), level.getMaxY());
        if (minY > maxY) return List.of();

        var sections = new ArrayList<Section>();
        for (int x = min.getX() & ~15; x <= max.getX(); x += 16) {
            for (int z = min.getZ() & ~15; z <= max.getZ(); z += 16) {
                var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) continue;
                for (int y = minY & ~15; y <= maxY; y += 16) {
                    var section = chunk.getSections()[(y - level.getMinY()) >> 4];
                    if (section.hasOnlyAir()) continue;
                    double nearest = center.distanceToSqr(Math.clamp(center.x, x + .5, x + 15.5),
                            Math.clamp(center.y, y + .5, y + 15.5), Math.clamp(center.z, z + .5, z + 15.5));
                    if (nearest <= radius * radius) {
                        sections.add(new Section(section, nearest,
                                Math.max(x, min.getX()), Math.max(y, minY), Math.max(z, min.getZ()),
                                Math.min(x + 15, max.getX()), Math.min(y + 15, maxY), Math.min(z + 15, max.getZ())));
                    }
                }
            }
        }
        sections.sort(Comparator.comparingDouble(Section::nearestSquared));
        return sections;
    }

    private int scan(Section section, BiPredicate<BlockPos, BlockState> accepts, BlockPos.MutableBlockPos pos,
                     PriorityQueue<Hit> hits, int remaining) {
        double cutoff = hits.size() == limit ? hits.element().distanceSquared() : radius * radius;
        for (int y = section.minY(); y <= section.maxY(); y++) {
            for (int z = section.minZ(); z <= section.maxZ(); z++) {
                for (int x = section.minX(); x <= section.maxX(); x++) {
                    double distance = center.distanceToSqr(x + .5, y + .5, z + .5);
                    if (distance > cutoff) continue;
                    if (remaining-- <= 0) return 0;
                    var state = section.blocks().getBlockState(x & 15, y & 15, z & 15);
                    if (state.isAir() || !area.contains(new Vec3(x + .5, y + .5, z + .5))
                            || !accepts.test(pos.set(x, y, z), state)) continue;
                    var hit = new Hit(x, y, z, distance);
                    if (hits.size() == limit) {
                        if (ORDER.compare(hit, hits.element()) >= 0) continue;
                        hits.remove();
                    }
                    hits.add(hit);
                    if (hits.size() == limit) cutoff = hits.element().distanceSquared();
                }
            }
        }
        return remaining;
    }

    private record Section(LevelChunkSection blocks, double nearestSquared, int minX, int minY, int minZ,
                           int maxX, int maxY, int maxZ) {}
    private record Hit(int x, int y, int z, double distanceSquared) {}
}
