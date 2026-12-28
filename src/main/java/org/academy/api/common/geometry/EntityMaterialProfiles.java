package org.academy.api.common.geometry;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Server-authoritative body-local occupancy. Register on both sides before entities start ticking.
 * Axes span the standing hitbox, +Y up, +Z forward at body yaw zero. */
public final class EntityMaterialProfiles {
    private static final Map<EntityType<?>, MaterialGrid> REGISTERED = new ConcurrentHashMap<>();
    public static final MaterialGrid HUMANOID = MaterialGrid.box(3,12,3,13,16,13)
            .union(MaterialGrid.box(4,6,5,12,12,11))
            .union(MaterialGrid.box(0,6,5,4,12,11)).union(MaterialGrid.box(12,6,5,16,12,11))
            .union(MaterialGrid.box(4,0,5,8,6,11)).union(MaterialGrid.box(9,0,5,13,6,11));
    private static final MaterialGrid CREEPER = MaterialGrid.box(2,11,2,14,16,14)
            .union(MaterialGrid.box(2,4,5,14,11,11))
            .union(MaterialGrid.box(1,0,0,7,4,7)).union(MaterialGrid.box(9,0,0,15,4,7))
            .union(MaterialGrid.box(1,0,9,7,4,16)).union(MaterialGrid.box(9,0,9,15,4,16));

    private EntityMaterialProfiles() {}

    public static void register(EntityType<?> type, MaterialGrid grid) {
        if (grid.count() == 0 || grid.components().size() != 1) throw new IllegalArgumentException("Expected a connected rig");
        if (REGISTERED.putIfAbsent(type, grid) != null) throw new IllegalStateException("Duplicate material profile for "+type);
    }

    public static MaterialGrid original(LivingEntity target) {
        var registered = REGISTERED.get(target.getType());
        if (registered != null) return registered;
        if (target instanceof AbstractSkeleton || target instanceof Zombie) return HUMANOID;
        return target.getType() == EntityTypes.CREEPER ? CREEPER : MaterialGrid.FULL;
    }
}
