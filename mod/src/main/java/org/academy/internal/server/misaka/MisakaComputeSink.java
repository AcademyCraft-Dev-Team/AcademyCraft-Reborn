package org.academy.internal.server.misaka;

import org.jspecify.annotations.Nullable;

import java.util.Locale;

public enum MisakaComputeSink {
    CP(true),
    ITERATION(false),
    DAMAGE(false),
    DISASSEMBLE(false);

    public static final int COUNT = values().length;

    private final boolean appliesEffect;

    MisakaComputeSink(boolean appliesEffect) {
        this.appliesEffect = appliesEffect;
    }

    public static @Nullable MisakaComputeSink byId(int id) {
        var values = values();
        if (id < 0 || id >= values.length) {
            return null;
        }
        return values[id];
    }

    public static int[] clampAllocations(int @Nullable [] raw) {
        var result = new int[COUNT];
        if (raw == null) {
            return result;
        }
        int sum = 0;
        for (int i = 0; i < COUNT; i++) {
            int value = i < raw.length ? Math.clamp(raw[i], 0, 100) : 0;
            if (sum + value > 100) {
                value = 100 - sum;
            }
            result[i] = value;
            sum += value;
        }
        return result;
    }

    public static int sum(int @Nullable [] percents) {
        if (percents == null) {
            return 0;
        }
        int sum = 0;
        for (int i = 0; i < Math.min(COUNT, percents.length); i++) {
            sum += Math.max(0, percents[i]);
        }
        return sum;
    }

    public int id() {
        return ordinal();
    }

    public String serializedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean appliesEffect() {
        return appliesEffect;
    }
}
