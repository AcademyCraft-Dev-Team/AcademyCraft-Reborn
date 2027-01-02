package org.academy.hack.coremod.transform;

import java.util.Set;

final class VectorIntegrityPolicy {
    private static final Set<String> SHARED = Set.of(
            "org/academy/api/common/damage/DamageComposition",
            "org/academy/internal/common/world/damagesource/CTAEntityActuallyHurt",
            "org/academy/internal/common/world/damagesource/CTADamageUtil",
            "org/academy/internal/common/world/damagesource/AcademyDamageRules",
            "org/academy/internal/common/world/damagesource/SkillDamageUtil",
            "org/academy/internal/common/entitycontrol/EntityControlApi",
            "org/academy/internal/common/entitycontrol/TrueHealthOffsetRuntime",
            "org/academy/internal/server/damage/AbilityDamageService",
            "org/academy/internal/server/damage/HealthLossGuards",
            "org/academy/internal/server/entity/SurvivalDefense",
            "org/academy/internal/server/entity/SurvivalDefenseRuntime",
            "org/academy/internal/server/ability/VectorDefenseProtection",
            "org/academy/internal/client/ability/VectorReflectionClientRuntime");

    private VectorIntegrityPolicy() {
    }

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
