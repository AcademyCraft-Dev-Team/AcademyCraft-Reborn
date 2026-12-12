package org.academy.internal.common.ability.accelerator.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Read-only trimming before the capture transaction checks the exact collision shapes. */
record KineticLiftSelection(List<BlockPos> positions, double height) {
    private static final double CEILING_MARGIN = 0.25;

    static KineticLiftSelection fit(List<BlockPos> candidates, BlockPos seed, int desiredHeight,
                                    Predicate<BlockPos> blocked) {
        // Detached overhangs stay in the world, so they must obstruct the sweep below.
        var selected = connectedTo(seed, new HashSet<>(candidates));
        var top = seed;
        while (selected.contains(top.above())) top = top.above();
        int clearance = 0;
        while (clearance <= desiredHeight && !blocked.test(top.above(clearance + 1))) clearance++;
        if (clearance == 0) return new KineticLiftSelection(List.of(), 0);

        // Leave room for the controller to settle. A deep plug still trapped in its socket
        // after a short lift would collide with the floor as soon as it was thrown.
        double height = Math.min(desiredHeight, clearance - CEILING_MARGIN);
        int bottom = seed.getY() - Math.max(0, (int) height - 1);
        int ceiling = clearance > desiredHeight ? Integer.MAX_VALUE : top.getY() + clearance + 1;
        var movable = new HashSet<BlockPos>();
        // A rejected cap becomes an obstacle for the cells underneath it.
        var descending = Comparator.comparingInt((BlockPos position) -> position.getY()).reversed();
        for (var position : selected.stream().sorted(descending).toList()) {
            if (position.getY() < bottom || position.getY() >= ceiling) continue;
            boolean clear = true;
            for (int dy = 1; dy <= Math.ceil(height); dy++) {
                var above = position.above(dy);
                if (!movable.contains(above) && blocked.test(above)) {
                    clear = false;
                    break;
                }
            }
            if (clear) movable.add(position);
        }
        var connected = movable.size() == selected.size() ? selected : connectedTo(seed, movable);
        return new KineticLiftSelection(candidates.stream().filter(connected::contains).toList(), height);
    }

    private static Set<BlockPos> connectedTo(BlockPos seed, Set<BlockPos> movable) {
        var connected = new HashSet<BlockPos>();
        if (!movable.contains(seed)) return connected;
        var pending = new ArrayDeque<BlockPos>();
        pending.add(seed);
        connected.add(seed);
        var directions = Direction.values();
        while (!pending.isEmpty()) {
            var position = pending.remove();
            for (var direction : directions) {
                var adjacent = position.relative(direction);
                if (movable.contains(adjacent) && connected.add(adjacent)) pending.add(adjacent);
            }
        }
        return connected;
    }
}
