package org.academy.api.common.ability;

/**
 * A visible skill granted by a progression system, never by development or bulk learning.
 * Implementations must also check their authoritative unlock in {@link Skill#isAccessible}.
 */
public interface ProgressionReward {
    /** Opt in only this common reward for categories without regular common skills. */
    default boolean supportsCategory(AbilityCategory category) {
        return false;
    }
}
