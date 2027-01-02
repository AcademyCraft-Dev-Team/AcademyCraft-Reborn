package org.academy.internal.common.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.*;
import org.academy.internal.common.structure.physics.NativePhysicsRuntime;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.jspecify.annotations.Nullable;
import java.io.IOException;
import java.util.*;

public final class RuntimeStructureRegions implements StructureServices.Regions {
    private static @Nullable AABB publishedBounds(ServerLevel host, StructureHandle handle) {
        var origin = handle.pose().worldOrigin();
        AABB occupied = null;
        for (var projection : host.getEntitiesOfClass(NativeStructureProjectionEntity.class,
                new AABB(origin, origin).inflate(32))) {
            if (projection.isRemoved() || !projection.viewState().reference().equals(handle.reference())) continue;
            for (var box : projection.worldCollisionBoxes()) occupied = occupied == null ? box : occupied.minmax(box);
        }
        return occupied;
    }

    private static @Nullable AABB requireAdoptableCohort(ServerLevel host, NativeStructureRuntime runtime,
                                                         StructurePhysicsRegion region) {
        if (region.status() != StructurePhysicsRegion.Status.READY
                && !List.of("awaiting_saved_geometry", "awaiting_geometry", "awaiting_rebound_geometry")
                .contains(region.diagnostic())) {
            throw new IllegalStateException("The overlapping physics region cannot currently resume: " + region.diagnostic());
        }
        AABB required = null;
        for (var member : runtime.savedPhysicsEntries(host, region.id())) {
            var handle = runtime.resolve(member.reference()).orElse(null);
            var attachment = member.physicsAttachment();
            if (!member.active() || member.quarantined() || attachment == null || !attachment.resumeAllowed()
                    || handle == null || handle.lifecycle() != StructureLifecycle.ACTIVE) {
                throw new IllegalStateException("The overlapping physics region has an unavailable saved member");
            }
            var occupied = publishedBounds(host, handle);
            if (occupied == null)
                throw new IllegalStateException("The overlapping physics region has unpublished geometry");
            required = required == null ? occupied : required.minmax(occupied);
        }
        return required;
    }

    private static boolean contains(AABB outer, AABB inner) {
        return outer.minX <= inner.minX && outer.minY <= inner.minY && outer.minZ <= inner.minZ
                && outer.maxX >= inner.maxX && outer.maxY >= inner.maxY && outer.maxZ >= inner.maxZ;
    }

    @Override
    public Optional<String> physicalBackendProblem(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        var status = StructureBackendRouter.status(server);
        return switch (status.mode()) {
            case SABLE -> Optional.empty();
            case NATIVE -> {
                try {
                    NativePhysicsRuntime.configuredArtifact();
                    yield Optional.empty();
                } catch (IOException | RuntimeException unavailable) {
                    yield Optional.of("native_physics_unavailable:" + unavailable.getMessage());
                }
            }
            default -> Optional.of(status.mode().name().toLowerCase(Locale.ROOT) + ":" + status.diagnostic());
        };
    }

    @Override
    public Optional<StructurePhysicsRegion> activeRegion(ServerLevel host, StructureRef reference) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        return NativeStructureRuntime.existing(host.getServer())
                .flatMap(runtime -> runtime.activePhysicsRegion(host, reference));
    }

    @Override
    public Optional<StructurePhysicsRegion> attachedRegion(ServerLevel host, StructureRef reference) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        return NativeStructureRuntime.existing(host.getServer())
                .flatMap(runtime -> runtime.attachedPhysicsRegion(host, reference));
    }

    @Override
    public StructurePhysicsRegion adoptExistingRegion(ServerLevel host, StructureRef reference) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        if (!NativeStructureRuntime.ID.equals(reference.backend())
                || !host.dimension().location().equals(reference.dimension())) {
            throw new IllegalArgumentException("Only a legacy native structure in this host can be adopted");
        }
        var existing = attachedRegion(host, reference).orElse(null);
        if (existing != null) return existing;
        var runtime = NativeStructureRuntime.backend(host.getServer());
        var handle = runtime.resolve(reference).orElseThrow(
                () -> new IllegalStateException("The retained structure is not active"));
        var occupied = publishedBounds(host, handle);
        if (occupied == null)
            throw new IllegalStateException("The retained structure has no published collision geometry");
        var candidates = new LinkedHashMap<UUID, StructurePhysicsRegion>();
        for (var candidate : runtime.loadedReferences()) {

            attachedRegion(host, candidate).ifPresent(region -> candidates.putIfAbsent(region.id(), region));
        }
        for (var shared : candidates.values()) {
            if (!contains(shared.bounds(), occupied)) continue;
            if (shared.hasActiveControl()) {
                throw new IllegalStateException("The containing physics region has active control");
            }
            requireAdoptableCohort(host, runtime, shared);
            AcademyCraft.LOGGER.info("LEGACY_STRUCTURE_ADOPTION_CONTAINED structure={} region={}"
                            + " status={} diagnostic={} occupied={} bounds={}",
                    reference, shared.id(), shared.status(), shared.diagnostic(), occupied, shared.bounds());
            shared.attach(handle);
            return shared;
        }
        var corners = List.of(BlockPos.containing(occupied.minX, occupied.minY, occupied.minZ),
                BlockPos.containing(occupied.maxX - 1.0E-6, occupied.maxY - 1.0E-6, occupied.maxZ - 1.0E-6));
        var bounds = StructureCapturePhysics.regionBounds(host, corners);
        if (bounds == null) throw new IllegalStateException("The retained structure does not fit a physics region");
        for (var shared : candidates.values()) {
            if (!shared.bounds().inflate(1.0).intersects(bounds)) continue;
            if (shared.hasActiveControl()) {
                throw new IllegalStateException("The overlapping physics region has active control");
            }
            var cohort = requireAdoptableCohort(host, runtime, shared);
            var required = cohort == null ? occupied : occupied.minmax(cohort);
            var previous = shared.bounds();
            var rebased = StructurePhysics.adoptionBounds(previous, required);
            AcademyCraft.LOGGER.info("LEGACY_STRUCTURE_ADOPTION_CANDIDATE structure={} region={}"
                            + " status={} diagnostic={} occupied={} bounds={} proposed={}",
                    reference, shared.id(), shared.status(), shared.diagnostic(), occupied, previous, rebased);
            if (rebased == null || !shared.rebind(rebased)) continue;
            try {
                shared.attach(handle);
                return shared;
            } catch (RuntimeException failure) {

                if (!shared.rebind(previous)) failure.addSuppressed(
                        new IllegalStateException("Could not restore the previous physics region bounds"));
                throw failure;
            }
        }
        var region = openRegion(host, bounds);
        try {
            region.attach(handle);
            return region;
        } catch (RuntimeException failure) {
            try {
                region.close();
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    @Override
    public StructurePhysicsRegion openRegion(ServerLevel host, AABB bounds) {
        Objects.requireNonNull(host, "host");
        StructurePhysics.requireBounds(bounds);
        return NativeStructureRuntime.backend(host.getServer()).openPhysicsRegion(host, bounds);
    }

    @Override
    public Optional<AABB> savedRegionBounds(ServerLevel host) {
        Objects.requireNonNull(host, "host");
        return NativeStructureRuntime.backend(host.getServer()).savedPhysicsRegionBounds(host);
    }

    @Override
    public List<StructurePhysicsRegionInfo> savedRegions(ServerLevel host) {
        Objects.requireNonNull(host, "host");
        return NativeStructureRuntime.backend(host.getServer()).savedPhysicsRegions(host);
    }

    @Override
    public StructurePhysicsRegion resumeRegion(ServerLevel host) {
        Objects.requireNonNull(host, "host");
        return NativeStructureRuntime.backend(host.getServer()).resumePhysicsRegion(host);
    }

    @Override
    public StructurePhysicsRegion resumeRegion(ServerLevel host, UUID regionId) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(regionId, "regionId");
        return NativeStructureRuntime.backend(host.getServer()).resumePhysicsRegion(host, regionId);
    }

    @Override
    public StructurePhysicsRecovery recoverFailedRegion(ServerLevel host, UUID regionId) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(regionId, "regionId");
        var result = NativeStructureRuntime.backend(host.getServer()).recoverPhysicsRegion(host, regionId);
        var status = switch (result.status()) {
            case RECOVERED -> StructurePhysicsRecovery.Status.RECOVERED;
            case WAITING -> StructurePhysicsRecovery.Status.WAITING;
            case REJECTED -> StructurePhysicsRecovery.Status.REJECTED;
        };
        return new StructurePhysicsRecovery(status, result.region(), result.diagnostic());
    }

    @Override
    public boolean discardSavedRegion(ServerLevel host) {
        Objects.requireNonNull(host, "host");
        return NativeStructureRuntime.backend(host.getServer()).discardSavedPhysicsRegion(host);
    }

    @Override
    public boolean discardSavedRegion(ServerLevel host, UUID regionId) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(regionId, "regionId");
        return NativeStructureRuntime.backend(host.getServer()).discardSavedPhysicsRegion(host, regionId);
    }
}
