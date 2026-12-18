package org.academy.api.common.structure.upgrade;

import static org.academy.AcademyCraft.STRUCTURES;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.academy.api.common.structure.StructureTerrainBreakPolicy;

import java.util.List;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureCaptureRequest;

public final class StructureCaptureClearance {
    private StructureCaptureClearance() {}

    public static StructureOperation.Result<StructureCaptureRequest> prepareSelection(
            ServerLevel host, Entity actor, StructureCaptureRequest capture) {
        return STRUCTURES.upgrades().prepareSelection(host, actor, capture);
    }

    public static int clearSoftObstacles(ServerLevel host, Entity actor, StructureCaptureRequest capture,
                                         double liftHeight) {
        return STRUCTURES.upgrades().clearSoftObstacles(host, actor, capture, liftHeight);
    }

    public record Selection(StructureCaptureRequest request, List<StructureTerrainBreakPolicy.Candidate> soft,
                            java.util.Map<BlockPos, org.academy.api.common.structure.StructureBlockData> images) {
        public Selection { soft = List.copyOf(soft); images = java.util.Map.copyOf(images); }
    }
}
