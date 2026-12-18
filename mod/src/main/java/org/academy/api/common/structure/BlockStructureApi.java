package org.academy.api.common.structure;

import static org.academy.AcademyCraft.STRUCTURES;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

public final class BlockStructureApi {
    private BlockStructureApi() {
    }

    public static BlockStructureCaptureResult capture(
            ServerLevel level,
            Iterable<BlockPos> positions
    ) {
        return capture(level, positions, BlockStructureCaptureOptions.defaults());
    }

    public static BlockStructureCaptureResult capture(
            ServerLevel level,
            Iterable<BlockPos> positions,
            BlockStructureCaptureOptions options
    ) {
        return STRUCTURES.blocks().capture(level, positions, options);
    }

    public static BlockStructureCaptureResult captureConnected(
            ServerLevel level,
            BlockPos seed,
            BlockStructureCaptureOptions options
    ) {
        return STRUCTURES.blocks().captureConnected(level, seed, options);
    }

    public static BlockStructureSelectionResult selectConnected(
            ServerLevel level,
            BlockPos seed,
            int maximumBlocks,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return STRUCTURES.blocks().selectConnected(level, seed, maximumBlocks, policy);
    }

    public static BlockStructureSelectionResult selectSphere(
            ServerLevel level,
            BlockPos center,
            double radius,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return STRUCTURES.blocks().selectSphere(level, center, radius, policy);
    }

    public static BlockStructureSelectionResult selectEllipsoid(
            ServerLevel level,
            BlockPos center,
            double horizontalRadius,
            double verticalRadius,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return selectEllipsoid(
                level,
                center,
                horizontalRadius,
                verticalRadius,
                horizontalRadius,
                policy
        );
    }

    public static BlockStructureSelectionResult selectEllipsoid(
            ServerLevel level,
            BlockPos center,
            double xRadius,
            double yRadius,
            double zRadius,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return STRUCTURES.blocks().selectEllipsoid(level, center, xRadius, yRadius, zRadius, policy);
    }

    public static BlockStructureSelectionResult selectEllipsoidWithCubeCore(
            ServerLevel level,
            BlockPos center,
            double horizontalRadius,
            double verticalRadius,
            int cubeRadius,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return STRUCTURES.blocks().selectEllipsoidWithCubeCore(level, center, horizontalRadius, verticalRadius, cubeRadius, policy);
    }

    public static BlockStructureSelectionResult selectLowerEllipsoidWithUpperCylinder(
            ServerLevel level,
            BlockPos center,
            double horizontalRadius,
            double verticalRadius,
            double cylinderRadius,
            int cylinderHeight,
            BlockStructureCaptureOptions.CapturePolicy policy
    ) {
        return STRUCTURES.blocks().selectLowerEllipsoidWithUpperCylinder(level, center, horizontalRadius, verticalRadius, cylinderRadius, cylinderHeight, policy);
    }

    public static Optional<BlockStructure> findLookedAt(
            Entity viewer,
            double maximumRange,
            Predicate<BlockStructure> filter
    ) {
        if (!Double.isFinite(maximumRange)
                || maximumRange <= 0.0 || maximumRange > 256.0) {
            return Optional.empty();
        }
        var start = viewer.getEyePosition();
        var containingStructure = viewer.level().getEntities(
                        viewer,
                        viewer.getBoundingBox().expandTowards(start.subtract(viewer.position()))
                                .inflate(1.0e-4),
                        candidate -> candidate instanceof BlockStructure structure
                                && candidate.isAlive()
                                && candidate.isPickable()
                                && filter.test(structure)
                                && viewerInsideStructureBounds(
                                candidate.getBoundingBox(), viewer.getBoundingBox(),
                                viewer.position(), start))
                .stream()
                .min(Comparator.comparingDouble(candidate ->
                        candidate.getBoundingBox().getCenter().distanceToSqr(start)));
        if (containingStructure.isPresent()
                && containingStructure.get() instanceof BlockStructure structure) {
            return Optional.of(structure);
        }
        var direction = viewer.getLookAngle();
        if (direction.lengthSqr() <= 1.0e-8) return Optional.empty();
        var end = start.add(direction.scale(maximumRange));
        var blockHit = viewer.level().clip(new ClipContext(
                start,
                end,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                viewer
        ));
        if (blockHit.getType() != HitResult.Type.MISS) end = blockHit.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(
                viewer.level(),
                viewer,
                start,
                end,
                viewer.getBoundingBox().expandTowards(end.subtract(start)).inflate(1.0),
                candidate -> candidate instanceof BlockStructure structure
                        && candidate.isAlive()
                        && candidate.isPickable()
                        && filter.test(structure),
                0.3f
        );
        return hit != null && hit.getEntity() instanceof BlockStructure structure
                ? Optional.of(structure)
                : Optional.empty();
    }

    public static boolean isViewerInside(Entity viewer, BlockStructure structure) {
        return viewer.level() == structure.asEntity().level()
                && viewerInsideStructureBounds(
                structure.asEntity().getBoundingBox(),
                viewer.getBoundingBox(),
                viewer.position(),
                viewer.getEyePosition()
        );
    }

    static boolean viewerInsideStructureBounds(
            AABB structureBounds,
            AABB viewerBounds,
            Vec3 position,
            Vec3 eyePosition
    ) {
        return (structureBounds.contains(position)
                || structureBounds.contains(eyePosition)
                || structureBounds.intersects(viewerBounds));
    }

    public static List<BlockPos> cropImmediatelyBlocked(
            ServerLevel level,
            Iterable<BlockPos> candidates,
            Direction movementDirection
    ) {
        return STRUCTURES.blocks().cropImmediatelyBlocked(level, candidates, movementDirection);
    }

    public static List<BlockPos> cropImmediatelyBlocked(
            ServerLevel level, Iterable<BlockPos> candidates, Direction movementDirection,
            Predicate<BlockPos> passThrough
    ) {
        return STRUCTURES.blocks().cropImmediatelyBlocked(level, candidates, movementDirection, passThrough);
    }

    public static List<BlockPos> cropNonFullBlocks(
            ServerLevel level,
            Iterable<BlockPos> candidates
    ) {
        return STRUCTURES.blocks().cropNonFullBlocks(level, candidates);
    }

    public static List<BlockPos> cropToForwardHalfSpace(
            Iterable<BlockPos> candidates,
            Vec3 origin,
            Vec3 forward,
            double minimumForwardDistance
    ) {
        return STRUCTURES.blocks().cropToForwardHalfSpace(candidates, origin, forward, minimumForwardDistance);
    }

    public static Optional<BlockStructure> spawn(
            ServerLevel level,
            BlockStructureSnapshot snapshot,
            Vec3 position
    ) {
        return spawn(level, snapshot, position, true, false);
    }

    public static Optional<BlockStructure> spawn(
            ServerLevel level,
            BlockStructureSnapshot snapshot,
            Vec3 position,
            boolean gravityEnabled,
            boolean restoreWhenSettled
    ) {
        return STRUCTURES.blocks().spawn(level, snapshot, position, gravityEnabled, restoreWhenSettled);
    }
}
