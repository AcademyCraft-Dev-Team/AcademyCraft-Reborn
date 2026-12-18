package org.academy.api.server.ability.vector;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.api.server.ability.AbilityActorContext;

@FunctionalInterface
public interface VectorOperationAuthority {
    boolean mayOperate(AbilityActorContext actor, Projectile effect, VectorOperationRequest request);

    default boolean mayHit(AbilityActorContext actor, Projectile effect, Entity target) {
        return true;
    }
}
