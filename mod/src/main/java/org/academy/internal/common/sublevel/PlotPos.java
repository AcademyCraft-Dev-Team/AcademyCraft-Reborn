package org.academy.internal.common.sublevel;

public record PlotPos(int x, int z) {
    public PlotPos {
        if (x < 0 || z < 0) throw new IllegalArgumentException("Plot coordinates cannot be negative");
    }
}
