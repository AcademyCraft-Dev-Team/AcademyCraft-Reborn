package org.academy.api.common.misaka;

/** Pure equipment scaling shared by runtime, tooltips and external controllers. Rates are MSk/s. */
public final class EquipmentPerformance {
    private EquipmentPerformance() {
    }

    public static float cpCapacity(float rate, float cpPerMsk) {
        if (!Float.isFinite(rate) || !Float.isFinite(cpPerMsk)) return 0;
        return Math.max(0, rate) * Math.max(0, cpPerMsk);
    }

    public static double physicalPoints(float rate) {
        if (!Float.isFinite(rate) || rate <= 0) return 0;
        return 400.0 * rate / (200.0 + rate);
    }

    public static float excessExhaustionPerTick(double boost, double naturalMuscle, double naturalDexterity) {
        double excess = Math.max(0, boost - Math.max(0, naturalMuscle))
                + Math.max(0, boost - Math.max(0, naturalDexterity));
        return Double.isFinite(excess) ? (float) Math.min(0.2, excess * 0.0001) : 0;
    }

    public static double lockRange(float rate) {
        return Float.isFinite(rate) && rate > 0 ? 16 + Math.min(50, rate) * 0.32 : 0;
    }
}
