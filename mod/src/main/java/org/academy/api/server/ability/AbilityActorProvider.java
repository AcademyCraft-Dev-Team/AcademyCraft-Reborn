package org.academy.api.server.ability;

import org.academy.internal.server.ability.HostileTargets;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.AbilityActorState;

public interface AbilityActorProvider {
    @org.jspecify.annotations.Nullable AbilityActorState state(LivingEntity actor);
    void setState(LivingEntity actor, AbilityActorState state);
    default void changed(LivingEntity actor) {}
    default boolean canAct(LivingEntity actor) { return actor.isAlive() && !actor.isSleeping(); }
    default boolean mayTarget(LivingEntity actor, LivingEntity target) {
        return HostileTargets.isHostile(actor, target);
    }

    default boolean maySupport(LivingEntity actor, LivingEntity target) {
        return actor == target || org.academy.internal.server.team.TeamRelations.areAllied(actor, target)
                || org.academy.internal.server.team.TeamRelations.areAllied(target, actor);
    }
}
