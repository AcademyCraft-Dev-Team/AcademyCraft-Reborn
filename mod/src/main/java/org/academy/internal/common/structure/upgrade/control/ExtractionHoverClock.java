package org.academy.internal.common.structure.upgrade.control;

final class ExtractionHoverClock {
    private final int maximumTicks;
    private int elapsedTicks;
    private int observedTick;
    private boolean observed;
    private boolean stableInTick;

    ExtractionHoverClock(int maximumTicks) {
        if (maximumTicks < 0) throw new IllegalArgumentException("Negative hover duration");
        this.maximumTicks = maximumTicks;
    }

    int observe(int serverTick, boolean stable) {
        if (!observed || observedTick != serverTick) {

            if (observed && serverTick - observedTick == 1 && stableInTick && elapsedTicks < maximumTicks) {
                elapsedTicks++;
            }
            observed = true;
            observedTick = serverTick;
            stableInTick = stable;
        } else {
            stableInTick &= stable;
        }
        return elapsedTicks;
    }

    int elapsedTicks() {
        return elapsedTicks;
    }
}
