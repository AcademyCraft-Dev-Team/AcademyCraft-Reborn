package org.academy.internal.common.structure;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.upgrade.*;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.academy.api.common.structure.*;
import org.academy.internal.common.structure.teleport.LiveStructureTeleport;
import org.academy.internal.common.structure.transaction.StructureCaptureCoordinator;

public final class RuntimeStructureWorld implements StructureServices.World {
    @Override
    public StructureBackend backend(MinecraftServer server) {
        return StructureBackendRouter.backend(Objects.requireNonNull(server, "server"));
    }

    @Override
    public StructureBackendStatus status(MinecraftServer server) {
        return StructureBackendRouter.status(Objects.requireNonNull(server, "server"));
    }

    @Override
    public java.util.Optional<StructureHandle> resolve(MinecraftServer server, StructureRef reference) {
        return StructureBackendRouter.resolve(Objects.requireNonNull(server, "server"),
                Objects.requireNonNull(reference, "reference"));
    }

    @Override
    public StructurePresentationStatus presentationStatus(MinecraftServer server, StructureRef reference) {
        return StructureBackendRouter.presentationStatus(Objects.requireNonNull(server, "server"),
                Objects.requireNonNull(reference, "reference"));
    }

    @Override
    public java.util.List<StructureProximity> nearby(ServerLevel host, Vec3 center, double radius) {
        return org.academy.internal.common.structure.space.LoadedStructureProximity.nearby(host, center, radius);
    }

    @Override
    public Optional<StructureProximity> proximity(ServerLevel host, StructureRef reference, Vec3 point) {
        return org.academy.internal.common.structure.space.LoadedStructureProximity.proximity(host, reference, point);
    }

    @Override
    public Optional<StructureHit> raycast(ServerLevel host, Vec3 worldFrom, Vec3 worldTo) {
        return StructureBackendRouter.raycast(host, worldFrom, worldTo);
    }

    @Override
    public Optional<StructureHit> raycast(ServerLevel host, Vec3 worldFrom, Vec3 worldTo,
                                                ClipContext.Block shape) {
        return StructureBackendRouter.raycast(host, worldFrom, worldTo, shape);
    }

    @Override
    public boolean clearSightline(ServerLevel host, Vec3 worldFrom, Vec3 worldTo) {
        return StructureBackendRouter.clearSightline(host, worldFrom, worldTo);
    }

    @Override
    public StructureHitValidation validate(ServerLevel host, Vec3 trustedWorldFrom,
                                                  Vec3 trustedWorldTo, StructureHit proposed) {
        return StructureBackendRouter.validate(host, trustedWorldFrom, trustedWorldTo, proposed);
    }

    @Override
    public StructureHitValidation validate(ServerLevel host, Vec3 trustedWorldFrom,
                                                  Vec3 trustedWorldTo, StructureHit proposed,
                                                  ClipContext.Block shape) {
        return StructureBackendRouter.validate(host, trustedWorldFrom, trustedWorldTo, proposed, shape);
    }

    @Override
    public StructureTeleports.Result check(ServerLevel host, Entity actor, StructureTeleports.Request request) {
        return LiveStructureTeleport.check(host, actor, request);
    }

    @Override
    public StructureTeleports.Result teleport(ServerLevel host, Entity actor, StructureTeleports.Request request) {
        return LiveStructureTeleport.teleport(host, actor, request);
    }

    @Override
    public StructureTeleports.Result teleportBatch(ServerLevel host, Entity actor, java.util.List<StructureTeleports.Request> requests) {
        return LiveStructureTeleport.teleportBatch(host, actor, requests);
    }

    @Override
    public StructureCaptureResult capture(ServerLevel host, StructureCaptureRequest request) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(request, "request");
        return StructureCaptureCoordinator.capture(host, request);
    }

    @Override
    public Optional<StructureCaptureResult> poll(MinecraftServer server, UUID transactionId) {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(transactionId, "transactionId");
        return StructureCaptureCoordinator.poll(server, transactionId);
    }

    @Override
    public boolean discard(MinecraftServer server, StructureRef reference) {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(reference, "reference");
        return StructureCaptureCoordinator.discard(server, reference);
    }

    @Override
    public Optional<StructureDynamics.State> motion(ServerLevel host, StructureRef reference) {
        return StructureBackendRouter.motion(host, reference);
    }
}
