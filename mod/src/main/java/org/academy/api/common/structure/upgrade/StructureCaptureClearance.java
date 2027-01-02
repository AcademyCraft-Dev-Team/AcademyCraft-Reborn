package org.academy.api.common.structure.upgrade;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.StructureTerrainBreakPolicy;

import java.util.List;
import java.util.Map;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureCaptureClearance {
    private StructureCaptureClearance() {
    }

    public static StructureOperation.Result<StructureCaptureRequest> prepareSelection(
            ServerLevel host, Entity actor, StructureCaptureRequest capture) {
        return STRUCTURES.upgrades().prepareSelection(host, actor, capture);
    }

    public static int clearSoftObstacles(ServerLevel host, Entity actor, StructureCaptureRequest capture,
                                         double liftHeight) {
        return STRUCTURES.upgrades().clearSoftObstacles(host, actor, capture, liftHeight);
    }

    public record Selection(StructureCaptureRequest request, List<StructureTerrainBreakPolicy.Candidate> soft,
                            Map<BlockPos, StructureBlockData> images) {
        public Selection {
            soft = List.copyOf(soft);
            images = Map.copyOf(images);
        }
    }
}
