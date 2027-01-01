package org.academy.api.common.structure;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureQueries {
    public static final double MAX_RAY_LENGTH = 256.0;

    private StructureQueries() {
    }

    public static List<StructureProximity> nearby(ServerLevel host, Vec3 center, double radius) {
        return STRUCTURES.world().nearby(host, center, radius);
    }

    public static Optional<StructureProximity> proximity(ServerLevel host, StructureRef reference, Vec3 point) {
        return STRUCTURES.world().proximity(host, reference, point);
    }

    public static Optional<StructureHit> raycast(ServerLevel host, Vec3 worldFrom, Vec3 worldTo) {
        return STRUCTURES.world().raycast(host, worldFrom, worldTo);
    }

    public static Optional<StructureHit> raycast(ServerLevel host, Vec3 worldFrom, Vec3 worldTo,
                                                 ClipContext.Block shape) {
        return STRUCTURES.world().raycast(host, worldFrom, worldTo, shape);
    }

    public static boolean clearSightline(ServerLevel host, Vec3 worldFrom, Vec3 worldTo) {
        return STRUCTURES.world().clearSightline(host, worldFrom, worldTo);
    }

    public static StructureHitValidation validate(ServerLevel host, Vec3 trustedWorldFrom,
                                                  Vec3 trustedWorldTo, StructureHit proposed) {
        return STRUCTURES.world().validate(host, trustedWorldFrom, trustedWorldTo, proposed);
    }

    public static StructureHitValidation validate(ServerLevel host, Vec3 trustedWorldFrom,
                                                  Vec3 trustedWorldTo, StructureHit proposed,
                                                  ClipContext.Block shape) {
        return STRUCTURES.world().validate(host, trustedWorldFrom, trustedWorldTo, proposed, shape);
    }
}
