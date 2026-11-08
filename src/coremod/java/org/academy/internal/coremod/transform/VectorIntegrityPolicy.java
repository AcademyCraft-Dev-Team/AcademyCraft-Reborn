package org.academy.internal.coremod.transform;

import java.util.Set;

/** Own-code integrity domains. Optional mods are deliberately not named here. */
final class VectorIntegrityPolicy {
    private static final Set<String> SHARED = Set.of(
            "org/academy/api/common/damage/DamageComposition",
            "org/academy/internal/common/world/damagesource/CTAEntityActuallyHurt",
            "org/academy/internal/common/world/damagesource/CTADamageUtil",
            "org/academy/internal/common/world/damagesource/AcademyDamageRules",
            "org/academy/internal/common/world/damagesource/SkillDamageUtil",
            "org/academy/internal/common/entitycontrol/EntityControlApi",
            "org/academy/internal/common/entitycontrol/TrueHealthOffsetRuntime",
            "org/academy/api/server/damage/AbilityDamageService",
            "org/academy/api/server/damage/HealthDamageObservations",
            "org/academy/api/server/damage/HealthLossGuards",
            "org/academy/api/server/entity/EntityExecutionService",
            "org/academy/api/server/entity/VitalSuppressionService",
            "org/academy/internal/server/entity/EntityExecutionRuntime",
            "org/academy/internal/server/entity/VitalSuppressionRuntime",
            "org/academy/internal/server/entity/SurvivalDefenseRuntime",
            "org/academy/api/server/ability/VectorGuardActions",
            "org/academy/api/server/ability/VectorWingActions",
            "org/academy/internal/client/ability/VectorReflectionClientRuntime");

    private VectorIntegrityPolicy() {}

    static boolean protects(String internalName) {
        if (internalName.startsWith("org/academy/internal/common/ability/accelerator/")
                || internalName.startsWith("org/academy/api/common/ability/vector/")
                || internalName.startsWith("org/academy/api/server/ability/vector/")
                || internalName.startsWith("org/academy/internal/server/time/")
                || internalName.startsWith("org/academy/internal/client/time/")
                || internalName.startsWith("org/academy/internal/common/authority/")) return true;
        int nested = internalName.indexOf('$');
        return SHARED.contains(nested < 0 ? internalName : internalName.substring(0, nested));
    }
}
