package org.academy.api.server.ability;

import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.AbilityActorState;

/** Adapts identity/state ownership without copying an entity's state into a second store. */
public interface AbilityActorProvider {
    @org.jspecify.annotations.Nullable AbilityActorState state(LivingEntity actor);
    void setState(LivingEntity actor, AbilityActorState state);
    default void changed(LivingEntity actor) {}
    default boolean canAct(LivingEntity actor) { return actor.isAlive() && !actor.isSleeping(); }
    default boolean mayTarget(LivingEntity actor, LivingEntity target) {
        return org.academy.api.server.ability.HostileTargets.isHostile(actor, target);
    }
    /** Explicit support admission, separate from hostile attack targeting. */
    default boolean maySupport(LivingEntity actor, LivingEntity target) {
        return actor == target || org.academy.api.server.team.TeamRelations.areAllied(actor, target)
                || org.academy.api.server.team.TeamRelations.areAllied(target, actor);
    }
}
