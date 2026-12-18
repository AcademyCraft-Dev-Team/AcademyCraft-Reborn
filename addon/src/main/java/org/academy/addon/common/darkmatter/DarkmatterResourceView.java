package org.academy.addon.common.darkmatter;

public record DarkmatterResourceView(
        float naturalMatter,
        float createdMatter,
        float createdCpDebt,
        float reservedMatter,
        float baseCapacity,
        float effectiveCapacity
) {
    public float totalMatter() {
        return naturalMatter + createdMatter;
    }
}
