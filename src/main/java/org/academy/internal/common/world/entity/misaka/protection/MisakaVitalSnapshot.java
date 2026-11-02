package org.academy.internal.common.world.entity.misaka.protection;

/** Immutable accepted state. Raw entity fields are mirrors, never a new baseline. */
record MisakaVitalSnapshot(float health, float maximum, boolean incapacitated, long revision) {
    static final float MINIMUM_HEALTH = 1.0f;
    static final float MINIMUM_MAXIMUM = 20.0f;

    static MisakaVitalSnapshot initial() {
        return new MisakaVitalSnapshot(20.0f, 20.0f, false, 0);
    }

    MisakaVitalSnapshot withHealth(float requested) {
        if (!Float.isFinite(requested)) return this;
        float accepted = Math.clamp(requested, MINIMUM_HEALTH, maximum);
        return new MisakaVitalSnapshot(accepted, maximum, accepted == MINIMUM_HEALTH, revision + 1);
    }

    MisakaVitalSnapshot withMaximum(float requested) {
        if (!Float.isFinite(requested)) return this;
        float accepted = Math.max(MINIMUM_MAXIMUM, requested);
        float hp = Math.min(health, accepted);
        return new MisakaVitalSnapshot(hp, accepted, hp == MINIMUM_HEALTH, revision + 1);
    }
}
