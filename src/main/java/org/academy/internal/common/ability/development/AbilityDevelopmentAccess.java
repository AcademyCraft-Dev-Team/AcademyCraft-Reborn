package org.academy.internal.common.ability.development;

import org.academy.api.common.ability.DevelopmentSource;
import org.jspecify.annotations.Nullable;

/**
 * Shared access policy for portable and full-size ability developers.
 */
public final class AbilityDevelopmentAccess {
    public static final int PORTABLE_MIN_SKILL_LEVEL = 1;
    public static final int PORTABLE_MAX_SKILL_LEVEL = 3;
    public static final int PORTABLE_MAX_ABILITY_LEVEL = 3;
    public static final int MAX_ABILITY_LEVEL = 5;

    private AbilityDevelopmentAccess() {
    }

    public static boolean canLearnSkill(@Nullable DevelopmentSource source, int recommendedLevel) {
        if (source == null) return false;
        return source instanceof DevelopmentSource.BlockDevelopmentSource
                || recommendedLevel >= PORTABLE_MIN_SKILL_LEVEL
                && recommendedLevel <= PORTABLE_MAX_SKILL_LEVEL;
    }

    public static boolean canDevelopAbilityLevel(@Nullable DevelopmentSource source, int targetLevel) {
        if (source == null || targetLevel < 1 || targetLevel > MAX_ABILITY_LEVEL) return false;
        return source instanceof DevelopmentSource.BlockDevelopmentSource
                || targetLevel <= PORTABLE_MAX_ABILITY_LEVEL;
    }
}
