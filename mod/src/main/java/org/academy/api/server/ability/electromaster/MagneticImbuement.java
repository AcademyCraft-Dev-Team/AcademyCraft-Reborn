package org.academy.api.server.ability.electromaster;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureSpaces;

import java.util.Map;
import java.util.WeakHashMap;

import static org.academy.AcademyCraft.STRUCTURES;

public final class MagneticImbuement {
    public static final int DURATION_TICKS = 200;
    public static final double IRON_SAND_COST = 10;
    private static final Map<Entity, Long> ENTITIES = new WeakHashMap<>();

    private MagneticImbuement() {
    }

    public static boolean active(Entity entity) {
        return entity.level() instanceof ServerLevel level && level.getServer().isSameThread()
                && ENTITIES.getOrDefault(entity, 0L) > level.getServer().getTickCount();
    }

    public static void apply(ServerLevel level, Entity entity) {
        if (!level.getServer().isSameThread() || entity.level() != level) return;
        ENTITIES.put(entity, (long) level.getServer().getTickCount() + DURATION_TICKS);
    }

    public static boolean active(ServerLevel level, StructureRef reference) {
        var server = level.getServer();
        return server.isSameThread() && reference.dimension().equals(level.dimension().identifier())
                && STRUCTURES.upgrades().magnetic(server, reference);
    }

    public static void apply(ServerLevel level, StructureRef reference) {
        var server = level.getServer();
        if (!server.isSameThread()) return;
        if (reference.dimension().equals(level.dimension().identifier()) && StructureSpaces.resolve(server, reference).isPresent()) {
            STRUCTURES.upgrades().magnetize(server, reference);
        }
    }
}
