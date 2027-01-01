package org.academy.api.common.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.UUID;

public interface StructureTerrainBreakPolicy {
    Sweep scan(ServerLevel host, StructureRef reference, StructurePose previousPose,
               StructurePose currentPose, List<AABB> localCollisionBoxes, Limits limits);

    BreakPlan authorize(ServerLevel host, Entity actor, Sweep sweep, boolean dropItems, Limits limits);

    BreakResult apply(ServerLevel host, Entity actor, BreakPlan plan, Limits limits);

    record Limits(int visitedCells, int shapeTests, int destroyedBlocks) {
    }

    record Candidate(BlockPos position, BlockState observedState) {
    }

    record Sweep(StructureRef reference, long geometryVersion, long simulationTick,
                 StructurePose previousPose, StructurePose currentPose,
                 List<Candidate> candidates, boolean budgetExhausted) {
    }

    record BreakPlan(Sweep sweep, UUID actorId, List<Candidate> permitted, boolean dropItems) {
    }

    record BreakResult(List<BlockPos> destroyed, List<BlockPos> rejected, boolean budgetExhausted) {
    }
}
