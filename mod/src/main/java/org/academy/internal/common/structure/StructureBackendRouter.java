package org.academy.internal.common.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.*;
import org.academy.internal.common.structure.physics.NativeStructureTraction;
import org.academy.internal.common.structure.space.NativeStructureQueries;
import org.academy.internal.common.structure.transaction.CaptureTarget;
import org.academy.internal.common.structure.transaction.NativeCaptureTarget;
import org.academy.internal.common.structure.transaction.SubLevelCaptureTarget;
import org.academy.internal.common.sublevel.SubLevelServer;
import org.academy.internal.common.sublevel.SubLevelQueries;
import org.academy.internal.common.sublevel.SubLevelDirectControl;
import org.academy.internal.common.sublevel.SubLevelSkillSupport;
import org.academy.internal.common.sublevel.SubLevelId;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;

public final class StructureBackendRouter {
    private StructureBackendRouter() {}

    public static StructureBackendStatus status(MinecraftServer server) {
        requireThread(server);
        return new StructureBackendStatus(StructureBackendStatus.Mode.NATIVE, 0, "native");
    }

    public static boolean privateBlockPosition(ServerLevel host, BlockPos position) {
        requireThread(host.getServer());
        return org.academy.internal.common.structure.space.NativeStructureDimensions.isStorageLevel(host.dimension());
    }

    public static java.util.List<org.academy.internal.common.structure.upgrade.damage.DamageDomain> damageDomains(
            ServerLevel host, net.minecraft.world.phys.AABB area, int maximum) {
        requireThread(host.getServer());
        return org.academy.internal.common.sublevel.SubLevelDamageAccess.nearby(host, area, maximum);
    }

    public static Optional<org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess> orientationAccess(
            ServerLevel host, StructureRef reference) {
        requireThread(host.getServer());
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            return Optional.of(org.academy.internal.common.sublevel.SubLevelOrientationAccess.INSTANCE);
        }
        return Optional.empty();
    }

    public static java.util.List<org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess> orientationBackends(
            ServerLevel host) {
        requireThread(host.getServer());
        var result = new java.util.ArrayList<org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess>();
        if (SubLevelServer.runtime(host).isPresent()) {
            result.add(org.academy.internal.common.sublevel.SubLevelOrientationAccess.INSTANCE);
        }
        return java.util.List.copyOf(result);
    }

    public static boolean nativeEnabled(MinecraftServer server) {
        return status(server).mode() == StructureBackendStatus.Mode.NATIVE;
    }

    public static Optional<CaptureTarget> captureTarget(ServerLevel host, boolean physical) {
        Objects.requireNonNull(host, "host");
        var server = host.getServer();
        requireThread(server);
        return physical
                ? SubLevelServer.runtime(host).map(runtime -> new SubLevelCaptureTarget(server))
                : Optional.of(new NativeCaptureTarget(server));
    }

    public static StructureBackend backend(MinecraftServer server) {
        requireThread(server);
        return NativeStructureRuntime.backend(server);
    }

    public static Optional<StructureHandle> resolve(MinecraftServer server, StructureRef reference) {
        Objects.requireNonNull(reference, "reference");
        if (SubLevelStructureRefs.isSubLevel(reference)) return SubLevelQueries.resolve(server, reference);
        return backend(server).resolve(reference);
    }

    public static Optional<StructureDynamics.State> motion(ServerLevel host, StructureRef reference) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        requireThread(host.getServer());
        if (host.getServer().getLevel(host.dimension()) != host
                || !host.dimension().identifier().equals(reference.dimension())) return Optional.empty();
        if (SubLevelStructureRefs.isSubLevel(reference)) return SubLevelQueries.motion(host, reference);
        return StructurePhysics.activeRegion(host, reference)
                .filter(region -> region.status() == StructurePhysicsRegion.Status.READY)
                .flatMap(region -> region.motion(reference)).map(StructureDynamics.State::from);
    }

    public static StructurePresentationStatus presentationStatus(MinecraftServer server, StructureRef reference) {
        Objects.requireNonNull(reference, "reference");
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            return SubLevelQueries.resolve(server, reference).isPresent()
                    ? StructurePresentationStatus.VISIBLE : StructurePresentationStatus.NOT_ACTIVE;
        }
        return NativeStructureRuntime.backend(server).presentationStatus(reference);
    }

    public static Optional<StructureHit> raycast(ServerLevel host, Vec3 from, Vec3 to) {
        return raycast(host, from, to, net.minecraft.world.level.ClipContext.Block.OUTLINE);
    }

    public static Optional<StructureHit> raycast(ServerLevel host, Vec3 from, Vec3 to,
                                                net.minecraft.world.level.ClipContext.Block shape) {
        validateRay(host, from, to);
        var legacy = NativeStructureQueries.raycast(host, from, to, shape);
        var subLevel = SubLevelQueries.raycast(host, from, to, shape);
        return subLevel.isPresent() && (legacy.isEmpty()
                || from.distanceToSqr(subLevel.get().worldPoint()) < from.distanceToSqr(legacy.get().worldPoint()))
                ? subLevel : legacy;
    }

    public static StructureHitValidation validate(ServerLevel host, Vec3 from, Vec3 to, StructureHit proposed) {
        return validate(host, from, to, proposed, net.minecraft.world.level.ClipContext.Block.OUTLINE);
    }

    public static StructureHitValidation validate(ServerLevel host, Vec3 from, Vec3 to, StructureHit proposed,
                                                   net.minecraft.world.level.ClipContext.Block shape) {
        validateRay(host, from, to);
        Objects.requireNonNull(proposed, "proposed");
        Objects.requireNonNull(shape, "shape");
        if (SubLevelStructureRefs.isSubLevel(proposed.block().structure())) {
            return SubLevelQueries.validate(host, from, to, proposed, shape);
        }
        var visible = raycast(host, from, to, shape);
        if (visible.isPresent() && !visible.get().block().structure().equals(proposed.block().structure())) {
            return StructureHitValidation.failure(StructureHitValidation.Status.NOT_VISIBLE);
        }
        return NativeStructureQueries.validate(host, from, to, proposed, shape);
    }

    public static boolean clearSightline(ServerLevel host, Vec3 from, Vec3 to) {
        validateRay(host, from, to);
        return NativeStructureQueries.clearSightline(host, from, to)
                && SubLevelQueries.raycast(host, from, to, net.minecraft.world.level.ClipContext.Block.OUTLINE).isEmpty();
    }

    public static StructureTraction.Acquisition acquire(Entity actor, UUID owner, StructureHit proposed,
            StructureTraction.Settings settings, BiPredicate<Entity, StructureHandle> permission) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(owner, "controllerId");
        Objects.requireNonNull(proposed, "hit");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(permission, "permission");
        if (!(actor.level() instanceof ServerLevel host)) return unavailable();
        if (SubLevelStructureRefs.isSubLevel(proposed.block().structure())) {
            return org.academy.internal.common.sublevel.SubLevelTraction.acquire(actor, owner, proposed, settings, permission);
        }
        return NativeStructureTraction.acquire(actor, owner, proposed, settings, permission);
    }

    public static void onBlockChanged(ServerLevel host, BlockPos position) {
        if (!host.getServer().isSameThread()) return;
        org.academy.internal.common.sublevel.SubLevelServer.onBlockChanged(host, position);
    }

    public static boolean launch(ServerLevel host, StructureRef reference, Vec3 direction, double speed) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        requireThread(host.getServer());
        if (host.getServer().getLevel(host.dimension()) != host
                || !host.dimension().identifier().equals(reference.dimension())) return false;
        boolean launched;
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            launched = SubLevelQueries.resolve(host.getServer(), reference).isPresent()
                    && SubLevelSkillSupport.launch(host.getServer(), new SubLevelId(reference.id()), direction, speed);
        } else {
            return false;
        }
        if (launched) org.academy.internal.common.structure.upgrade.control.LiveStructureOrientation.launched(host, reference);
        if (launched) org.academy.internal.common.structure.upgrade.control.LiveStructureExtraction.launched(host, reference);
        return launched;
    }

    public static boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor,
                                              UUID controlId, StructurePhysicsControl control) {
        return submitDirectControl(host, reference, actor, controlId, control, false);
    }

    public static boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor,
                                              UUID controlId, StructurePhysicsControl control,
                                              boolean holdOrientation) {
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            return SubLevelDirectControl.submit(host, reference, actor, controlId, control, holdOrientation);
        }
        return false;
    }

    public static boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor,
                                              UUID controlId, StructurePhysicsControl control,
                                              StructurePose holdPose) {
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            return SubLevelDirectControl.submit(host, reference, actor, controlId, control, holdPose);
        }
        return false;
    }

    public static StructureDirectControl.Probe probeDirectControl(ServerLevel host, StructureRef reference) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        requireThread(host.getServer());
        if (host.getServer().getLevel(host.dimension()) != host
                || !host.dimension().identifier().equals(reference.dimension())) {
            return StructureDirectControl.Probe.unavailable("host_mismatch");
        }
        if (SubLevelStructureRefs.isSubLevel(reference)) return SubLevelDirectControl.probe(host, reference);
        return StructureDirectControl.Probe.unavailable("direct_control_unsupported");
    }

    private static StructureTraction.Acquisition unavailable() {
        return new StructureTraction.Acquisition(StructureTraction.Status.NOT_AVAILABLE, Optional.empty());
    }

    private static void requireThread(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        if (!server.isSameThread()) throw new IllegalStateException("Structure access requires the server thread");
    }

    private static void validateRay(ServerLevel host, Vec3 from, Vec3 to) {
        Objects.requireNonNull(host, "host");
        requireThread(host.getServer());
        Objects.requireNonNull(from, "worldFrom");
        Objects.requireNonNull(to, "worldTo");
        double length = from.distanceTo(to);
        if (!Double.isFinite(from.x) || !Double.isFinite(from.y) || !Double.isFinite(from.z)
                || !Double.isFinite(to.x) || !Double.isFinite(to.y) || !Double.isFinite(to.z)
                || !Double.isFinite(length) || length < 1.0E-6 || length > StructureQueries.MAX_RAY_LENGTH) {
            throw new IllegalArgumentException("Structure ray must be finite, nonzero and at most 256 blocks");
        }
    }

}
