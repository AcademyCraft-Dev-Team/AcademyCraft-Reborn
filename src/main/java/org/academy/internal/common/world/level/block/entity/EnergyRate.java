package org.academy.internal.common.world.level.block.entity;

import java.util.Arrays;

public final class EnergyRate {
    public static final int WINDOW = 20;

    // Keep the current tick separate so a menu opened mid-tick sees only complete ticks.
    private final int[] amounts = new int[WINDOW + 1];
    private long latest = Long.MIN_VALUE;
    private boolean storageFull;

    void record(long tick, int amount) {
        if (amount <= 0) return;
        if (latest != tick) {
            if (latest == Long.MIN_VALUE || tick < latest || tick - latest >= amounts.length) {
                Arrays.fill(amounts, 0);
            } else {
                for (long next = latest + 1; next <= tick; next++) {
                    amounts[Math.floorMod(next, amounts.length)] = 0;
                }
            }
            latest = tick;
        }
        amounts[Math.floorMod(tick, amounts.length)] += amount;
    }

    void recordGeneration(long tick, int before, int after, int capacity) {
        storageFull = before >= capacity;
        record(tick, after - before);
    }

    public boolean storageFull() {
        return storageFull;
    }

    public int total(long now) {
        if (latest == Long.MIN_VALUE || latest > now || now - latest > WINDOW) return 0;
        int sum = 0;
        for (long tick = now - WINDOW; tick < now && tick <= latest; tick++) {
            sum += amounts[Math.floorMod(tick, amounts.length)];
        }
        return sum;
    }
}
