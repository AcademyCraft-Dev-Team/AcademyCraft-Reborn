package org.academy.internal.common.structure.transaction;

import org.academy.AcademyCraft;

import java.util.Locale;

public final class CaptureTimings {
    private static final boolean ENABLED = Boolean.getBoolean("academy.captureTimings");

    private CaptureTimings() {
    }

    public static boolean enabled() {
        return ENABLED;
    }

    public static long begin() {
        return ENABLED ? System.nanoTime() : 0L;
    }

    public static void record(String owner, String stage, long started) {
        if (!ENABLED || started == 0L) return;
        double millis = (System.nanoTime() - started) / 1_000_000.0;
        AcademyCraft.LOGGER.info("CAPTURE_STAGE owner={} stage={} ms={}", owner, stage, String.format(Locale.ROOT, "%.3f", millis));
    }
}
