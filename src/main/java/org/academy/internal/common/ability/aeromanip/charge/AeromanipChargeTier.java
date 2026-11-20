package org.academy.internal.common.ability.aeromanip.charge;

/** Shared release tiers for Aeromanipulation's tap/half/full charge gesture. */
public enum AeromanipChargeTier {
    INSTANT,
    HALF,
    FULL;

    public static final int HALF_CHARGE_TICKS = 8;
    public static final int FULL_CHARGE_TICKS = 24;

    public static AeromanipChargeTier fromTicks(long chargeTicks) {
        return fromTicks(chargeTicks, false);
    }

    public static AeromanipChargeTier fromTicks(long chargeTicks, boolean laminarCut) {
        if (chargeTicks >= FULL.minimumTicks(laminarCut)) return FULL;
        if (chargeTicks >= HALF.minimumTicks(laminarCut)) return HALF;
        return INSTANT;
    }

    public int minimumTicks(boolean laminarCut) {
        return switch (this) {
            case INSTANT -> 0;
            case HALF -> laminarCut ? 6 : HALF_CHARGE_TICKS;
            case FULL -> laminarCut ? 16 : FULL_CHARGE_TICKS;
        };
    }
}
