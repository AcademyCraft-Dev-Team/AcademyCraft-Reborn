package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.Skill;
import org.jspecify.annotations.Nullable;
import java.util.function.Predicate;

/** Shared effect adapter. The runtime alone owns resource payment and cooldowns. */
public interface AbilitySkillExecutor {
    Skill skill();
    int minimumLevel();
    int cooldownTicks();
    double range();
    default boolean requiresTarget() { return true; }
    default boolean permanent() { return false; }
    /** Sub-actions of an already maintained skill own their costs and cooldowns in their shared runtime. */
    default AbilityCastResult tryAction(AbilityActorContext actor, Identifier action,
                                        AbilityCastRequest request, Predicate<LivingEntity> permittedTarget) {
        return AbilityCastResult.UNSUPPORTED;
    }
    /** Return null for an instantaneous effect, a stoppable handle for a sustained effect. */
    @Nullable AbilityExecutionHandle start(AbilityActorContext actor, AbilityCastRequest request,
                                 Predicate<LivingEntity> permittedTarget);
}
