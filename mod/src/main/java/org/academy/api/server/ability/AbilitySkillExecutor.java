package org.academy.api.server.ability;

import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import java.util.function.Predicate;

public interface AbilitySkillExecutor {
    Skill skill();
    int minimumLevel();
    int cooldownTicks();
    double range();
    default boolean requiresTarget() { return true; }
    default boolean permanent() { return false; }

    default AbilityCastResult tryAction(AbilityActorContext actor, net.minecraft.resources.Identifier action,
                                        AbilityCastRequest request, Predicate<LivingEntity> permittedTarget) {
        return AbilityCastResult.UNSUPPORTED;
    }

    @org.jspecify.annotations.Nullable AbilityExecutionHandle start(AbilityActorContext actor, AbilityCastRequest request,
                                 Predicate<LivingEntity> permittedTarget);
}
