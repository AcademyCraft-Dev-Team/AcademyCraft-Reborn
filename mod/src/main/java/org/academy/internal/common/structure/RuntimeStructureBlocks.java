package org.academy.internal.common.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.upgrade.*;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.academy.api.common.structure.*;

public final class RuntimeStructureBlocks implements StructureServices.Blocks {
    @Override
    public BlockStructureCaptureResult capture(
            ServerLevel level,
            Iterable<BlockPos> positions,
            BlockStructureCaptureOptions options
    ) {
        return BlockStructureManager.capture(level, positions, options);
    }

    @Override
    public BlockStructureCaptureResult captureConnected(
            ServerLevel level,
            BlockPos seed,
            BlockStructureCaptureOptions options
    ) {
        return BlockStructureManager.captureConnected(level, seed, options);
    }

    @Override
    public BlockStructureSelectionResult selectConnected(
            ServerLevel level,
            BlockPos seed,
            int maximumBlocks,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return BlockStructureManager.selectConnected(
                level, seed, maximumBlocks, policy);
    }

    @Override
    public BlockStructureSelectionResult selectSphere(
            ServerLevel level,
            BlockPos center,
            double radius,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return BlockStructureManager.selectSphere(level, center, radius, policy);
    }

    @Override
    public BlockStructureSelectionResult selectEllipsoid(
            ServerLevel level,
            BlockPos center,
            double xRadius,
            double yRadius,
            double zRadius,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return BlockStructureManager.selectEllipsoid(
                level, center, xRadius, yRadius, zRadius, policy);
    }

    @Override
    public BlockStructureSelectionResult selectEllipsoidWithCubeCore(
            ServerLevel level,
            BlockPos center,
            double horizontalRadius,
            double verticalRadius,
            int cubeRadius,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return BlockStructureManager.selectEllipsoidWithCubeCore(
                level,
                center,
                horizontalRadius,
                verticalRadius,
                horizontalRadius,
                cubeRadius,
                policy
        );
    }

    @Override
    public BlockStructureSelectionResult selectLowerEllipsoidWithUpperCylinder(
            ServerLevel level,
            BlockPos center,
            double horizontalRadius,
            double verticalRadius,
            double cylinderRadius,
            int cylinderHeight,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return BlockStructureManager.selectLowerEllipsoidWithUpperCylinder(
                level,
                center,
                horizontalRadius,
                verticalRadius,
                horizontalRadius,
                cylinderRadius,
                cylinderHeight,
                policy
        );
    }

    @Override
    public List<BlockPos> cropImmediatelyBlocked(
            ServerLevel level,
            Iterable<BlockPos> candidates,
            Direction movementDirection
    ) {
        return BlockStructureManager.cropImmediatelyBlocked(
                level, candidates, movementDirection);
    }

    @Override
    public List<BlockPos> cropImmediatelyBlocked(
            ServerLevel level, Iterable<BlockPos> candidates, Direction movementDirection,
            Predicate<BlockPos> passThrough
    ) {
        return BlockStructureManager.cropImmediatelyBlocked(level, candidates, movementDirection, passThrough);
    }

    @Override
    public List<BlockPos> cropNonFullBlocks(
            ServerLevel level,
            Iterable<BlockPos> candidates
    ) {
        return BlockStructureManager.cropNonFullBlocks(
                level, candidates);
    }

    @Override
    public List<BlockPos> cropToForwardHalfSpace(
            Iterable<BlockPos> candidates,
            Vec3 origin,
            Vec3 forward,
            double minimumForwardDistance
    ) {
        return BlockStructureManager.cropToForwardHalfSpace(
                candidates, origin, forward, minimumForwardDistance);
    }

    @Override
    public Optional<BlockStructure> spawn(
            ServerLevel level,
            BlockStructureSnapshot snapshot,
            Vec3 position,
            boolean gravityEnabled,
            boolean restoreWhenSettled
    ) {
        return BlockStructureManager.spawn(
                level, snapshot, position, gravityEnabled, restoreWhenSettled);
    }

    @Override
    public BlockStructureKineticHandle propel(
            BlockStructure structure,
            Entity controller,
            BlockStructureForceProvider forceProvider,
            BlockStructureKineticOptions options,
            BlockStructureImpactHandler impactHandler
    ) {
        return BlockStructureKineticRuntime.start(
                structure, controller, forceProvider, options, impactHandler);
    }

    @Override
    public BlockStructureKineticHandle launch(
            BlockStructure structure,
            Entity controller,
            Vec3 initialVelocity,
            BlockStructureKineticOptions options,
            BlockStructureImpactHandler entityImpactHandler,
            BlockStructureWorldImpactHandler worldImpactHandler
    ) {
        return BlockStructureKineticRuntime.launch(
                structure,
                controller,
                initialVelocity,
                options,
                entityImpactHandler,
                worldImpactHandler
        );
    }

    @Override
    public boolean isActive(BlockStructure structure) {
        return BlockStructureKineticRuntime.isActive(structure);
    }

    @Override
    public void stop(BlockStructure structure) {
        BlockStructureKineticRuntime.stop(structure);
    }
}
