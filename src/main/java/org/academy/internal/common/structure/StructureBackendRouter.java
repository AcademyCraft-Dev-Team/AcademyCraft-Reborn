package org.academy.internal.common.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.*;
import org.academy.internal.common.structure.physics.NativeStructureTraction;
import org.academy.internal.common.structure.space.NativeStructureManifest;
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
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiPredicate;

/** Optional linkage is confined to an external bridge registered by a standalone compatibility mod. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class StructureBackendRouter {
    public static final Identifier SABLE_ID = AcademyCraft.academy("sable");
    private static final Map<MinecraftServer, Selection> SERVERS = new IdentityHashMap<>();
    private static final List<BridgeProvider> PROVIDERS = new CopyOnWriteArrayList<>();

    private StructureBackendRouter() {}

    /**
     * External compatibility mods register a {@link BridgeProvider} (via {@link #registerBridgeProvider}
     * or {@link ServiceLoader}) to supply an optional structure backend without bundling third-party
     * reflection or mixins in core AcademyCraft.
     */
    public interface BridgeProvider {
        /** Returns true when this provider should handle the current mod environment. */
        boolean isApplicable();

        /** Instantiates and validates the bridge for the given server. */
        Bridge createBridge(MinecraftServer server);
    }

    public static void registerBridgeProvider(BridgeProvider provider) {
        Objects.requireNonNull(provider, "provider");
        if (!PROVIDERS.contains(provider)) PROVIDERS.add(provider);
    }

    /** This neutral boundary contains no optional mod types, including in generic signatures. */
    public interface Bridge {
        default boolean privateBlockPosition(ServerLevel host, BlockPos position) { return false; }
        default java.util.List<org.academy.internal.common.structure.upgrade.damage.DamageDomain> damageDomains(
                ServerLevel host, net.minecraft.world.phys.AABB area, int maximum) { return java.util.List.of(); }
        default Optional<org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess> orientationAccess() {
            return Optional.empty();
        }
        Optional<StructureHandle> resolve(MinecraftServer server, StructureRef reference);
        Optional<StructureDynamics.State> motion(ServerLevel host, StructureRef reference);
        Optional<StructureHit> raycast(ServerLevel host, Vec3 from, Vec3 to);
        Optional<StructureHit> raycast(ServerLevel host, Vec3 from, Vec3 to, net.minecraft.world.level.ClipContext.Block shape);
        boolean clearSightline(ServerLevel host, Vec3 from, Vec3 to);
        StructureHitValidation validate(ServerLevel host, Vec3 from, Vec3 to, StructureHit proposed);
        StructureHitValidation validate(ServerLevel host, Vec3 from, Vec3 to, StructureHit proposed,
                                        net.minecraft.world.level.ClipContext.Block shape);
        StructurePresentationStatus presentationStatus(MinecraftServer server, StructureRef reference);
        StructureTraction.Acquisition acquire(Entity actor, UUID owner, StructureHit proposed,
                StructureTraction.Settings settings, BiPredicate<Entity, StructureHandle> permission);
        void onBlockChanged(ServerLevel host, BlockPos position);
        void shutdown(MinecraftServer server);

        /** Eager per-level observer registration; also used as the lazy fallback channel. */
        default void observeLevel(ServerLevel host) {
        }

        /** One bounded launch impulse; unsupported backends keep the structure untouched. */
        default boolean launch(ServerLevel host, StructureRef reference, Vec3 direction, double speed) {
            return false;
        }

        /** Direct linear velocity command (blocks/sec); unsupported backends keep the structure untouched. */
        default boolean setLinearVelocity(ServerLevel host, StructureRef reference, Vec3 velocity) {
            return false;
        }

        /** Queues one bounded control command; unsupported backends refuse. */
        default boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor,
                                            UUID controlId, StructurePhysicsControl control) {
            return false;
        }

        /** Non-mutating probe behind {@link StructureDirectControl}; unsupported backends refuse. */
        default StructureDirectControl.Probe probeDirectControl(ServerLevel host, StructureRef reference) {
            return StructureDirectControl.Probe.unavailable("direct_control_unsupported");
        }

        /** Neutral capture executor for this backend; empty when it has no capture path. */
        default Optional<CaptureTarget> captureTarget(MinecraftServer server) {
            return Optional.empty();
        }
    }

    public static StructureBackendStatus status(MinecraftServer server) { return selection(server).status; }

    public static boolean privateBlockPosition(ServerLevel host, BlockPos position) {
        requireThread(host.getServer());
        if (org.academy.internal.common.structure.space.NativeStructureDimensions.isStorageLevel(host.dimension())) return true;
        var selected = selection(host.getServer());
        return selected.bridge != null && selected.bridge.privateBlockPosition(host, position);
    }

    public static java.util.List<org.academy.internal.common.structure.upgrade.damage.DamageDomain> damageDomains(
            ServerLevel host, net.minecraft.world.phys.AABB area, int maximum) {
        requireThread(host.getServer());
        var result = new java.util.ArrayList<>(org.academy.internal.common.sublevel.SubLevelDamageAccess.nearby(host, area, maximum));
        var selected = selection(host.getServer());
        if (selected.status.mode() == StructureBackendStatus.Mode.INCOMPATIBLE
                || selected.status.mode() == StructureBackendStatus.Mode.MIGRATION_REQUIRED) {
            throw new IllegalStateException("damage_backend_coverage_unavailable");
        }
        if (selected.bridge != null) result.addAll(selected.bridge.damageDomains(host, area, maximum - result.size()));
        return java.util.List.copyOf(result);
    }

    /** Optional mod types stay behind the verified bridge. Local plots can coexist with Sable. */
    public static Optional<org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess> orientationAccess(
            ServerLevel host, StructureRef reference) {
        requireThread(host.getServer());
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            return Optional.of(org.academy.internal.common.sublevel.SubLevelOrientationAccess.INSTANCE);
        }
        if (!reference.backend().equals(SABLE_ID)) return Optional.empty();
        var selected = selection(host.getServer());
        return selected.bridge == null ? Optional.empty() : selected.bridge.orientationAccess();
    }

    public static java.util.List<org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess> orientationBackends(
            ServerLevel host) {
        requireThread(host.getServer());
        var result = new java.util.ArrayList<org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess>();
        if (SubLevelServer.runtime(host).isPresent()) {
            result.add(org.academy.internal.common.sublevel.SubLevelOrientationAccess.INSTANCE);
        }
        var selected = selection(host.getServer());
        if (selected.bridge != null) selected.bridge.orientationAccess().ifPresent(result::add);
        return java.util.List.copyOf(result);
    }

    public static boolean nativeEnabled(MinecraftServer server) {
        return status(server).mode() == StructureBackendStatus.Mode.NATIVE;
    }

    /** Returns the selected Sable capture executor, or empty when capture is unavailable. */
    public static Optional<CaptureTarget> captureTarget(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        var selected = selection(server);
        if (selected.bridge == null || selected.status.mode() != StructureBackendStatus.Mode.SABLE) {
            return Optional.empty();
        }
        return selected.bridge.captureTarget(server);
    }

    /** New native physical captures use plots; existing native references retain their backend. */
    public static Optional<CaptureTarget> captureTarget(ServerLevel host, boolean physical) {
        Objects.requireNonNull(host, "host");
        var server = host.getServer();
        requireThread(server);
        return switch (status(server).mode()) {
            case NATIVE -> physical
                    ? SubLevelServer.runtime(host).map(runtime -> new SubLevelCaptureTarget(server))
                    : Optional.of(new NativeCaptureTarget(server));
            case SABLE -> captureTarget(server);
            case MIGRATION_REQUIRED, INCOMPATIBLE -> Optional.empty();
        };
    }

    public static StructureBackend backend(MinecraftServer server) {
        var selected = selection(server);
        return selected.status.mode() == StructureBackendStatus.Mode.NATIVE
                ? NativeStructureRuntime.backend(server) : selected.backend;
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
        var selected = selection(host.getServer());
        if (selected.bridge != null && SABLE_ID.equals(reference.backend())) {
            return selected.bridge.motion(host, reference);
        }
        if (selected.status.mode() != StructureBackendStatus.Mode.NATIVE) return Optional.empty();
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
        var selected = selection(server);
        if (selected.bridge != null && SABLE_ID.equals(reference.backend())) {
            return selected.bridge.presentationStatus(server, reference);
        }
        return selected.status.mode() == StructureBackendStatus.Mode.NATIVE
                ? NativeStructureRuntime.backend(server).presentationStatus(reference)
                : StructurePresentationStatus.NOT_ACTIVE;
    }

    public static Optional<StructureHit> raycast(ServerLevel host, Vec3 from, Vec3 to) {
        return raycast(host, from, to, net.minecraft.world.level.ClipContext.Block.OUTLINE);
    }

    public static Optional<StructureHit> raycast(ServerLevel host, Vec3 from, Vec3 to,
                                                net.minecraft.world.level.ClipContext.Block shape) {
        validateRay(host, from, to);
        var selected = selection(host.getServer());
        if (selected.bridge != null) return selected.bridge.raycast(host, from, to, shape);
        if (selected.status.mode() != StructureBackendStatus.Mode.NATIVE) return Optional.empty();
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
        var selected = selection(host.getServer());
        if (selected.bridge != null && SABLE_ID.equals(proposed.block().structure().backend())) {
            return selected.bridge.validate(host, from, to, proposed, shape);
        }
        var visible = raycast(host, from, to, shape);
        if (visible.isPresent() && !visible.get().block().structure().equals(proposed.block().structure())) {
            return StructureHitValidation.failure(StructureHitValidation.Status.NOT_VISIBLE);
        }
        return selected.status.mode() == StructureBackendStatus.Mode.NATIVE
                ? NativeStructureQueries.validate(host, from, to, proposed, shape)
                : StructureHitValidation.failure(StructureHitValidation.Status.NOT_AVAILABLE);
    }

    public static boolean clearSightline(ServerLevel host, Vec3 from, Vec3 to) {
        validateRay(host, from, to);
        var selected = selection(host.getServer());
        if (selected.bridge != null) return selected.bridge.clearSightline(host, from, to);
        return selected.status.mode() == StructureBackendStatus.Mode.NATIVE
                && NativeStructureQueries.clearSightline(host, from, to)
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
        var selected = selection(host.getServer());
        if (selected.bridge != null && SABLE_ID.equals(proposed.block().structure().backend())) {
            return selected.bridge.acquire(actor, owner, proposed, settings, permission);
        }
        return selected.status.mode() == StructureBackendStatus.Mode.NATIVE
                ? NativeStructureTraction.acquire(actor, owner, proposed, settings, permission) : unavailable();
    }

    /** Called after ordinary chunk mutations. Never initializes a backend from world generation. */
    public static void onBlockChanged(ServerLevel host, BlockPos position) {
        if (!host.getServer().isSameThread()) return;
        org.academy.internal.common.sublevel.SubLevelServer.onBlockChanged(host, position);
        Selection selected;
        synchronized (SERVERS) { selected = SERVERS.get(host.getServer()); }
        if (selected != null && selected.bridge != null) selected.bridge.onBlockChanged(host, position);
    }

    /**
     * Routes one launch impulse to the selected backend. Sable bodies receive an exact velocity
     * replacement through their own physics pipeline; unavailable backends report failure so the
     * caller can release its control safely.
     */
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
            var selected = selection(host.getServer());
            launched = selected.bridge != null && SABLE_ID.equals(reference.backend())
                    && selected.bridge.launch(host, reference, direction, speed);
        }
        if (launched) org.academy.internal.common.structure.upgrade.control.LiveStructureOrientation.launched(host, reference);
        if (launched) org.academy.internal.common.structure.upgrade.control.LiveStructureExtraction.launched(host, reference);
        return launched;
    }

    /** Routes a direct linear velocity command (blocks/sec) to the selected external backend. */
    public static boolean setLinearVelocity(ServerLevel host, StructureRef reference, Vec3 velocity) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(velocity, "velocity");
        requireThread(host.getServer());
        if (host.getServer().getLevel(host.dimension()) != host
                || !host.dimension().identifier().equals(reference.dimension())) return false;
        var selected = selection(host.getServer());
        return selected.bridge != null && SABLE_ID.equals(reference.backend())
                && selected.bridge.setLinearVelocity(host, reference, velocity);
    }

    /** Queues one bounded control command in the selected backend. */
    public static boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor,
                                              UUID controlId, StructurePhysicsControl control) {
        return submitDirectControl(host, reference, actor, controlId, control, false);
    }

    /** Routes an optional orientation hold; only backends with angular authority consume it. */
    public static boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor,
                                              UUID controlId, StructurePhysicsControl control,
                                              boolean holdOrientation) {
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            return SubLevelDirectControl.submit(host, reference, actor, controlId, control, holdOrientation);
        }
        var selected = selection(host.getServer());
        return selected.bridge != null
                && selected.bridge.submitDirectControl(host, reference, actor, controlId, control);
    }

    /** Routes an explicit source-pose hold; local SubLevel normalizes to it once. */
    public static boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor,
                                              UUID controlId, StructurePhysicsControl control,
                                              StructurePose holdPose) {
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            return SubLevelDirectControl.submit(host, reference, actor, controlId, control, holdPose);
        }
        var selected = selection(host.getServer());
        return selected.bridge != null
                && selected.bridge.submitDirectControl(host, reference, actor, controlId, control);
    }

    /** Routes one direct-control probe without mutating world state. */
    public static StructureDirectControl.Probe probeDirectControl(ServerLevel host, StructureRef reference) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(reference, "reference");
        requireThread(host.getServer());
        if (host.getServer().getLevel(host.dimension()) != host
                || !host.dimension().identifier().equals(reference.dimension())) {
            return StructureDirectControl.Probe.unavailable("host_mismatch");
        }
        if (SubLevelStructureRefs.isSubLevel(reference)) return SubLevelDirectControl.probe(host, reference);
        var selected = selection(host.getServer());
        if (selected.bridge != null && SABLE_ID.equals(reference.backend())) {
            return selected.bridge.probeDirectControl(host, reference);
        }
        return StructureDirectControl.Probe.unavailable("direct_control_unsupported");
    }

    private static StructureTraction.Acquisition unavailable() {
        return new StructureTraction.Acquisition(StructureTraction.Status.NOT_AVAILABLE, Optional.empty());
    }

    private static Selection selection(MinecraftServer server) {
        requireThread(server);
        synchronized (SERVERS) {
            var existing = SERVERS.get(server);
            if (existing != null) return existing;
            var created = create(server);
            SERVERS.put(server, created);
            if (created.status.mode() != StructureBackendStatus.Mode.NATIVE) {
                AcademyCraft.LOGGER.info("Structure backend: {}", created.status);
            }
            return created;
        }
    }

    private static Selection create(MinecraftServer server) {
        var provider = findApplicableProvider();
        var mods = ModList.get();
        var sableLoaded = mods != null && mods.getModFileById("sable") != null;
        if (provider == null && !sableLoaded) {
            return new Selection(server,
                    new StructureBackendStatus(StructureBackendStatus.Mode.NATIVE, false, 0, "native"), null);
        }
        var preflight = NativeStructureManifest.inspect(server.getWorldPath(LevelResource.ROOT)
                .resolve("data/academy/native_structures"));
        if (provider == null) {
            AcademyCraft.LOGGER.warn(
                    "Sable is installed without the standalone academy_sable_compat mod; native structures remain inactive");
            return new Selection(server, decide(false, preflight, "sable_compat_not_installed"), null);
        }
        Bridge bridge = null;
        String reason;
        try {
            bridge = Objects.requireNonNull(provider.createBridge(server), "bridge");
            reason = preflight.requiresMigration() ? "native_content_retained_migration_required"
                    : "sable_loaded";
        } catch (RuntimeException | LinkageError unavailable) {
            reason = "sable_bridge_unavailable:" + unavailable.getClass().getSimpleName() + ":" + unavailable.getMessage();
            AcademyCraft.LOGGER.warn("External structure bridge disabled; native structures remain inactive", unavailable);
        }
        return new Selection(server, decide(bridge != null, preflight, reason), bridge);
    }

    private static @Nullable BridgeProvider findApplicableProvider() {
        for (var provider : PROVIDERS) {
            try {
                if (provider.isApplicable()) return provider;
            } catch (RuntimeException | LinkageError failure) {
                AcademyCraft.LOGGER.warn("External structure bridge provider check failed", failure);
            }
        }
        try {
            var iterator = ServiceLoader.load(BridgeProvider.class, StructureBackendRouter.class.getClassLoader()).iterator();
            while (iterator.hasNext()) {
                try {
                    var provider = iterator.next();
                    if (provider.isApplicable()) return provider;
                } catch (RuntimeException | LinkageError | ServiceConfigurationError failure) {
                    AcademyCraft.LOGGER.warn("External structure bridge SPI provider failed to load", failure);
                }
            }
        } catch (RuntimeException | LinkageError | ServiceConfigurationError failure) {
            AcademyCraft.LOGGER.warn("External structure bridge SPI lookup failed", failure);
        }
        return null;
    }

    static StructureBackendStatus decide(boolean compatible, NativeStructureManifest.Preflight preflight, String reason) {
        return new StructureBackendStatus(!compatible ? StructureBackendStatus.Mode.INCOMPATIBLE
                : preflight.requiresMigration() ? StructureBackendStatus.Mode.MIGRATION_REQUIRED
                : StructureBackendStatus.Mode.SABLE, compatible, preflight.structures(), reason);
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

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        Selection selected;
        synchronized (SERVERS) { selected = SERVERS.remove(event.getServer()); }
        if (selected != null && selected.bridge != null) selected.bridge.shutdown(event.getServer());
    }

    /**
     * Installs the backend observer as soon as each server level exists. The lazy first-access
     * registration inside the bridge remains as a fallback for levels created before this fires.
     */
    @SubscribeEvent public static void levelLoaded(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel host)) return;
        var selected = selection(host.getServer());
        if (selected.bridge != null) selected.bridge.observeLevel(host);
    }

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        var selected = selection(event.getServer());
        if (selected.bridge == null) return;
        for (var level : event.getServer().getAllLevels()) selected.bridge.observeLevel(level);
    }

    private static final class Selection {
        private final StructureBackendStatus status;
        private final @Nullable Bridge bridge;
        private final StructureBackend backend;

        private Selection(MinecraftServer server, StructureBackendStatus status, @Nullable Bridge bridge) {
            this.status = status;
            this.bridge = bridge;
            // Sable owns loading, persistence and gameplay block interaction. The currently
            // supported bridge must not imitate these contracts with unsafe assembly/removal.
            backend = new StructureBackend() {
                @Override public @NonNull Identifier id() { return SABLE_ID; }
                @Override public @NonNull Optional<StructureHandle> createEmpty(@NonNull ServerLevel host, @NonNull StructurePose pose) {
                    requireThread(server);
                    Objects.requireNonNull(host, "hostLevel");
                    Objects.requireNonNull(pose, "pose");
                    if (host.getServer() != server || server.getLevel(host.dimension()) != host) {
                        throw new IllegalArgumentException("Structure requires a live host");
                    }
                    return Optional.empty();
                }
                @Override public @NonNull Optional<StructureHandle> resolve(@NonNull StructureRef reference) {
                    requireThread(server);
                    Objects.requireNonNull(reference, "reference");
                    return bridge == null ? Optional.empty() : bridge.resolve(server, reference);
                }
                @Override public @NonNull Optional<StructureHandle> load(@NonNull StructureRef reference) { return resolve(reference); }
                @Override public boolean unload(@NonNull StructureRef reference) {
                    requireThread(server);
                    Objects.requireNonNull(reference, "reference");
                    return false;
                }
            };
        }
    }
}
