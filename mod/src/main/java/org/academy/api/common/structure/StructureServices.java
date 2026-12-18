package org.academy.api.common.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.upgrade.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

public record StructureServices(Blocks blocks, Regions regions, World world, Controls controls, Upgrades upgrades) {
    public interface Blocks {
        BlockStructureCaptureResult capture(
                ServerLevel level,
                Iterable<BlockPos> positions,
                BlockStructureCaptureOptions options
        );

        BlockStructureCaptureResult captureConnected(
                ServerLevel level,
                BlockPos seed,
                BlockStructureCaptureOptions options
        );

        BlockStructureSelectionResult selectConnected(
                ServerLevel level,
                BlockPos seed,
                int maximumBlocks,
                BlockStructureCaptureOptions.CapturePolicy policy
        );

        BlockStructureSelectionResult selectSphere(
                ServerLevel level,
                BlockPos center,
                double radius,
                BlockStructureCaptureOptions.CapturePolicy policy
        );

        BlockStructureSelectionResult selectEllipsoid(
                ServerLevel level,
                BlockPos center,
                double xRadius,
                double yRadius,
                double zRadius,
                BlockStructureCaptureOptions.CapturePolicy policy
        );

        BlockStructureSelectionResult selectEllipsoidWithCubeCore(
                ServerLevel level,
                BlockPos center,
                double horizontalRadius,
                double verticalRadius,
                int cubeRadius,
                BlockStructureCaptureOptions.CapturePolicy policy
        );

        BlockStructureSelectionResult selectLowerEllipsoidWithUpperCylinder(
                ServerLevel level,
                BlockPos center,
                double horizontalRadius,
                double verticalRadius,
                double cylinderRadius,
                int cylinderHeight,
                BlockStructureCaptureOptions.CapturePolicy policy
        );

        List<BlockPos> cropImmediatelyBlocked(
                ServerLevel level,
                Iterable<BlockPos> candidates,
                Direction movementDirection
        );

        List<BlockPos> cropImmediatelyBlocked(
                ServerLevel level, Iterable<BlockPos> candidates, Direction movementDirection,
                Predicate<BlockPos> passThrough
        );

        List<BlockPos> cropNonFullBlocks(
                ServerLevel level,
                Iterable<BlockPos> candidates
        );

        List<BlockPos> cropToForwardHalfSpace(
                Iterable<BlockPos> candidates,
                Vec3 origin,
                Vec3 forward,
                double minimumForwardDistance
        );

        Optional<BlockStructure> spawn(
                ServerLevel level,
                BlockStructureSnapshot snapshot,
                Vec3 position,
                boolean gravityEnabled,
                boolean restoreWhenSettled
        );

        BlockStructureKineticHandle propel(
                BlockStructure structure,
                Entity controller,
                BlockStructureForceProvider forceProvider,
                BlockStructureKineticOptions options,
                BlockStructureImpactHandler impactHandler
        );

        BlockStructureKineticHandle launch(
                BlockStructure structure,
                Entity controller,
                Vec3 initialVelocity,
                BlockStructureKineticOptions options,
                BlockStructureImpactHandler entityImpactHandler,
                BlockStructureWorldImpactHandler worldImpactHandler
        );

        boolean isActive(BlockStructure structure);

        void stop(BlockStructure structure);
    }

    public interface Regions {
        Optional<String> physicalBackendProblem(MinecraftServer server);

        Optional<StructurePhysicsRegion> activeRegion(ServerLevel host, StructureRef reference);

        Optional<StructurePhysicsRegion> attachedRegion(ServerLevel host, StructureRef reference);

        StructurePhysicsRegion adoptExistingRegion(ServerLevel host, StructureRef reference);

        StructurePhysicsRegion openRegion(ServerLevel host, AABB bounds);

        Optional<AABB> savedRegionBounds(ServerLevel host);

        List<StructurePhysicsRegionInfo> savedRegions(ServerLevel host);

        StructurePhysicsRegion resumeRegion(ServerLevel host);

        StructurePhysicsRegion resumeRegion(ServerLevel host, UUID regionId);

        StructurePhysicsRecovery recoverFailedRegion(ServerLevel host, UUID regionId);

        boolean discardSavedRegion(ServerLevel host);

        boolean discardSavedRegion(ServerLevel host, UUID regionId);
    }

    public interface World {
        StructureBackend backend(MinecraftServer server);

        StructureBackendStatus status(MinecraftServer server);

        java.util.Optional<StructureHandle> resolve(MinecraftServer server, StructureRef reference);

        StructurePresentationStatus presentationStatus(MinecraftServer server, StructureRef reference);

        java.util.List<StructureProximity> nearby(ServerLevel host, Vec3 center, double radius);

        Optional<StructureProximity> proximity(ServerLevel host, StructureRef reference, Vec3 point);

        Optional<StructureHit> raycast(ServerLevel host, Vec3 worldFrom, Vec3 worldTo);

        Optional<StructureHit> raycast(ServerLevel host, Vec3 worldFrom, Vec3 worldTo,
                                                    ClipContext.Block shape);

        boolean clearSightline(ServerLevel host, Vec3 worldFrom, Vec3 worldTo);

        StructureHitValidation validate(ServerLevel host, Vec3 trustedWorldFrom,
                                                      Vec3 trustedWorldTo, StructureHit proposed);

        StructureHitValidation validate(ServerLevel host, Vec3 trustedWorldFrom,
                                                      Vec3 trustedWorldTo, StructureHit proposed,
                                                      ClipContext.Block shape);

        StructureTeleports.Result check(ServerLevel host, Entity actor, StructureTeleports.Request request);

        StructureTeleports.Result teleport(ServerLevel host, Entity actor, StructureTeleports.Request request);

        StructureTeleports.Result teleportBatch(ServerLevel host, Entity actor, java.util.List<StructureTeleports.Request> requests);

        StructureCaptureResult capture(ServerLevel host, StructureCaptureRequest request);

        Optional<StructureCaptureResult> poll(MinecraftServer server, UUID transactionId);

        boolean discard(MinecraftServer server, StructureRef reference);

        Optional<StructureDynamics.State> motion(ServerLevel host, StructureRef reference);
    }

    public interface Controls {
        StructureTraction.Acquisition tryAcquire(Entity actor, UUID controllerId, StructureHit hit,
                                             StructureTraction.Settings settings, BiPredicate<Entity, StructureHandle> permission);

        boolean canObserveKinetic(ServerPlayer actor, StructureRef source);

        boolean observeKinetic(ServerPlayer actor, StructureRef source, int tier);

        boolean active(net.minecraft.server.MinecraftServer server, StructureRef source);

        void cancel(StructureRef reference, UUID controlId);

        StructureDirectControl.Probe leaseProbe(ServerLevel host, StructureRef reference);

        StructureDirectControl.Probe probeDirectControl(ServerLevel host, StructureRef reference);

        void activity(MinecraftServer server, StructureRef reference);

        boolean isSubLevel(StructureRef reference);

        boolean extracting(ServerLevel host, StructureRef reference);

        boolean orienting(ServerLevel host, StructureRef reference);

        boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor, UUID controlId,
                                    StructurePhysicsControl control, boolean holdOrientation);

        boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor, UUID controlId,
                                    StructurePhysicsControl control, StructurePose holdPose);
    }

    public interface Upgrades {
        StructureOperation.Result<StructureCaptureRequest> prepareSelection(
                ServerLevel host, Entity actor, StructureCaptureRequest capture);

        int clearSoftObstacles(ServerLevel host, Entity actor, StructureCaptureRequest capture,
                                             double liftHeight);

        void registerPolicy(MinecraftServer server, Identifier id, int version, StructureLaunches.Policy policy);

        StructureOperation.Result<StructureImpactFeed.LaunchAuthority> issue(
                StructureOperation.ActorContext actor, Identifier policy, Optional<UUID> owner,
                int lifetimeTicks, Optional<StructureRef> source);

        boolean revoke(ServerLevel host, UUID launchId);

        StructureExtraction extraction();

        StructureOrientation orientation();

        Optional<StructureOperation.Context> context(ServerLevel host, StructureRef reference, Entity actor);

        void cancel(ServerLevel host, StructureRef reference, UUID controlId);

        boolean controls(ServerLevel host, StructureRef reference, UUID controlId);

        StructureDamage damage();

        boolean magnetic(MinecraftServer server, StructureRef reference);

        void magnetize(MinecraftServer server, StructureRef reference);

        java.util.OptionalDouble estimateMass(ServerLevel host, StructureCaptureRequest capture);

        boolean current(ServerLevel host, StructureCaptureClearance.Selection selection);

        StructureOperation.Result<StructureCaptureClearance.Selection> inspectSelection(
                ServerLevel host, Entity actor, StructureCaptureRequest capture);

        StructureOperation.Result<Void> inspectPath(ServerLevel host, StructureCaptureClearance.Selection selection,
                                                       StructureExtraction.CaptureRequest request);

        int clearSelectionObstacles(ServerLevel host, Entity actor, StructureCaptureClearance.Selection selection,
                                    double height, java.util.function.BooleanSupplier active);

        StructureOperation.Result<StructureCaptureRequest> applySelection(ServerLevel host, Entity actor,
                StructureCaptureClearance.Selection selection, java.util.function.BooleanSupplier active);
    }
}
