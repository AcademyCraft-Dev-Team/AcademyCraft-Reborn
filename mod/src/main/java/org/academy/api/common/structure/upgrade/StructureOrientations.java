package org.academy.api.common.structure.upgrade;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureRef;

import java.util.Optional;
import java.util.UUID;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureOrientations {
    private StructureOrientations() {
    }

    public static StructureOrientation service() {
        return STRUCTURES.upgrades().orientation();
    }

    public static Optional<StructureOperation.Context> context(ServerLevel host, StructureRef reference, Entity actor) {
        return STRUCTURES.upgrades().context(host, reference, actor);
    }

    public static void cancel(ServerLevel host, StructureRef reference, UUID controlId) {
        STRUCTURES.upgrades().cancel(host, reference, controlId);
    }

    public static boolean controls(ServerLevel host, StructureRef reference, UUID controlId) {
        return STRUCTURES.upgrades().controls(host, reference, controlId);
    }
}
