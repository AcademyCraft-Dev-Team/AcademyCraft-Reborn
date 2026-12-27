package org.academy.internal.server.ability;

import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;

/**
 * Per-player cadence for optional structure discovery; no chunk tickets or world references.
 */
final class PropsStructureCheckState {
    static final int MOVING_INTERVAL = 20;
    static final int STATIONARY_INTERVAL = 200;
    private @Nullable ResourceLocation dimension;
    private long position;
    private long lastCheckTick;

    boolean shouldCheck(long tick, ResourceLocation currentDimension, long currentPosition, int phase) {
        if (Math.floorMod(tick, MOVING_INTERVAL) != Math.floorMod(phase, MOVING_INTERVAL)) return false;
        if (currentDimension.equals(dimension) && position == currentPosition
                && tick >= lastCheckTick && tick - lastCheckTick < STATIONARY_INTERVAL) return false;
        dimension = currentDimension;
        position = currentPosition;
        lastCheckTick = tick;
        return true;
    }
}
