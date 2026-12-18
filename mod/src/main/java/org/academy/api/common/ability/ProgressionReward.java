package org.academy.api.common.ability;

public interface ProgressionReward {

    default boolean supportsCategory(AbilityCategory category) {
        return false;
    }
}
