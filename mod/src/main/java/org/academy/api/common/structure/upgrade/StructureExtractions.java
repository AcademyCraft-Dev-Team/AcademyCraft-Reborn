package org.academy.api.common.structure.upgrade;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureRef;

import java.util.Optional;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureExtractions {
    private StructureExtractions() {
    }

    public static StructureExtraction service() {
        return STRUCTURES.upgrades().extraction();
    }

    public static Optional<StructureOperation.Context> context(ServerLevel host, StructureRef reference, Entity actor) {
        return StructureOrientations.context(host, reference, actor);
    }
}
