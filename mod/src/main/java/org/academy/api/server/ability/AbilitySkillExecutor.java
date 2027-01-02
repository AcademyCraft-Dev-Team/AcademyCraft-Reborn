package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.jspecify.annotations.Nullable;

import java.util.function.Predicate;

public interface AbilitySkillExecutor {
    Skill skill();

    int minimumLevel();

    int cooldownTicks();

    double range();

    default boolean requiresTarget() {
        return true;
    }

    default boolean permanent() {
        return false;
    }

    default AbilityCastResult tryAction(AbilityActorContext actor, Identifier action,
                                        AbilityCastRequest request, Predicate<LivingEntity> permittedTarget) {
        return AbilityCastResult.UNSUPPORTED;
    }

    @Nullable AbilityExecutionHandle start(AbilityActorContext actor, AbilityCastRequest request,
                                           Predicate<LivingEntity> permittedTarget);
}
