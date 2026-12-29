package org.academy.internal.common.world.entity.ability;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.world.entity.projectile.DarkmatterCreatureProjectile;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** A blocked candidate is a navigation hint, never a target shared with the swarm. */
final class BeetleFiringPositions {
    static final int SCAN_INTERVAL = 10;
    private static final int MAX_PROBES = 12;
    private static final int DETOUR_TICKS = 60;
    private static final int RETRY_TICKS = 40;
    private int detourUntil;
    private int retryAt;

    boolean moving() {
        return detourUntil != 0;
    }

    @Nullable LivingEntity acquire(DarkmatterBeetle beetle, List<LivingEntity> ranked,
                                    boolean homing, boolean flying, double speed) {
        var visible = firstClear(ranked, beetle.tickCount / SCAN_INTERVAL, candidate ->
                DarkmatterCreatureProjectile.hasClearShot(beetle, beetle.position(),
                        candidate.getBoundingBox().getCenter(), homing));
        if (visible != null || ranked.isEmpty()) {
            detourUntil = 0;
            retryAt = 0;
            return visible;
        }
        if (beetle.tickCount < retryAt) return null;
        if (!moving()) detourUntil = beetle.tickCount + DETOUR_TICKS;
        if (beetle.tickCount >= detourUntil || !reposition(beetle, ranked.getFirst(), homing, flying, speed)) {
            beetle.getNavigation().stop();
            detourUntil = 0;
            retryAt = beetle.tickCount + RETRY_TICKS;
        }
        return null;
    }

    static <T> @Nullable T firstClear(List<T> ranked, int scan, Predicate<T> clear) {
        // Always try the top threats first, then rotate the remaining probes in a crowded area.
        int fixed = MAX_PROBES / 2;
        for (int probe = 0; probe < Math.min(MAX_PROBES, ranked.size()); probe++) {
            int index = probe;
            if (ranked.size() > MAX_PROBES && probe >= fixed) {
                index = fixed + Math.floorMod(scan * fixed + probe - fixed, ranked.size() - fixed);
            }
            var candidate = ranked.get(index);
            if (clear.test(candidate)) return candidate;
        }
        return null;
    }

    private static boolean reposition(DarkmatterBeetle beetle, LivingEntity target, boolean homing,
                                      boolean flying, double speed) {
        var aim = target.getBoundingBox().getCenter();
        var positions = new LinkedHashSet<BlockPos>();
        for (var position : candidates(beetle.position(), target.position(), flying)) {
            var level = beetle.level();
            if (!level.isInWorldBounds(position) || !hasChunkAt(level, position)
                    || !level.getWorldBorder().isWithinBounds(position)) continue;
            var feet = Vec3.atBottomCenterOf(position);
            if (DarkmatterCreatureProjectile.hasClearShot(beetle, feet, aim, homing)) positions.add(position);
        }
        if (positions.isEmpty()) return false;
        // One multi-goal search, not a separate path computation per candidate.
        var navigation = beetle.getNavigation();
        var path = navigation.createPath(positions, 0);
        return path != null && path.canReach() && navigation.moveTo(path, speed);
    }

    static Set<BlockPos> candidates(Vec3 from, Vec3 target, boolean flying) {
        var radial = new Vec3(from.x - target.x, 0, from.z - target.z).normalize();
        if (radial.lengthSqr() < 1.0e-6) radial = new Vec3(1, 0, 0);
        var side = new Vec3(-radial.z, 0, radial.x);
        var positions = new LinkedHashSet<BlockPos>();
        for (int sign : new int[]{-1, 1}) {
            positions.add(BlockPos.containing(from.add(side.scale(3 * sign))));
            positions.add(BlockPos.containing(from.add(side.scale(6 * sign))));
            positions.add(BlockPos.containing(target.add(side.scale(3 * sign))));
        }
        positions.add(BlockPos.containing(target.add(radial.scale(3))));
        positions.add(BlockPos.containing(target.add(radial.scale(9))));
        if (flying) {
            positions.add(BlockPos.containing(from.add(0, 3, 0)));
            positions.add(BlockPos.containing(from.add(0, 6, 0)));
            positions.add(BlockPos.containing(target.add(radial.scale(5)).add(0, 3, 0)));
        }
        return positions;
    }
}
