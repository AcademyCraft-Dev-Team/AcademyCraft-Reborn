package org.academy.internal.common.ability.aeromanip.program;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramStructureMoveRequest;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramStructureControl;
import org.academy.api.common.ability.program.ProgramStructureOperationResult;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.upgrade.StructureCaptureExtractions;
import org.academy.internal.common.ability.program.ProgramStructureExtraction;
import org.academy.api.common.structure.StructureSpaces;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.ability.aeromanip.vfx.AeromanipVfx;
import org.academy.internal.common.ability.aeromanip.movement.HighSpeedJetStructureService;
import org.academy.internal.common.ability.aeromanip.skills.lv3.LaminarCutter;
import org.academy.internal.common.ability.aeromanip.skills.lv4.HighSpeedJet;
import org.academy.internal.common.ability.aeromanip.skills.lv4.VortexPull;
import org.academy.internal.common.ability.aeromanip.skills.lv5.AdiabaticCompression;
import org.academy.internal.common.ability.program.ProgramActionFailure;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.ProgramStructureCaptureMonitor;
import org.academy.internal.common.ability.program.StructureProgramActions;
import org.academy.internal.common.ability.program.SubLevelProgramControl;
import org.academy.internal.common.ability.program.ProgramOrientationControl;
import org.academy.internal.common.ability.program.StructureStaticizationRunner;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;
import org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Authoritative Minecraft-server adapter for Aeromanip programs.
 */
public final class ServerAeromanipProgramRuntime implements AeromanipProgramRuntime, ForwardingProgramTargetResolver {
    private final org.academy.internal.common.ability.program.ProgramImpulseAccumulator impulses =
            new org.academy.internal.common.ability.program.ProgramImpulseAccumulator();
    public static final double MAX_QUERY_RANGE = AbilityProgramSpatialRanges.forCategory(
            AeromanipProgramNodeCatalog.AEROMANIP).queryRange();
    public static final double MAX_ACTION_RANGE = AbilityProgramSpatialRanges.forCategory(
            AeromanipProgramNodeCatalog.AEROMANIP).actionRange();
    public static final int MAX_QUERY_RESULTS = ProgramFactor.Collection.MAX_MEMBERS;
    private static final float STRUCTURE_EXTRACT_COST = 30.0f;
    private static final float STRUCTURE_CONTROL_COST = 10.0f;
    private static final float STRUCTURE_MOVE_COST = 5.0f;
    private static final float STRUCTURE_LAUNCH_COST = 15.0f;
    private static final double MAXIMUM_MOVE_SECONDS = 10.0;
    private static final double MAXIMUM_LAUNCH_SECONDS = 60.0;

    private final ServerPlayer player;
    private final float costMultiplier;
    private final ServerProgramTargetResolver targets;
    private final ProgramReach actionReach;
    private final UUID runtimeToken = UUID.randomUUID();
    private final SubLevelProgramControl subLevelControls;
    private final ProgramOrientationControl orientationControls;
    private final org.academy.internal.common.ability.program.ServerStructureGroupControl groupControls;
    private @Nullable StructureRef pendingExtraction;
    private @Nullable UUID pendingCaptureOperation;
    private @Nullable ServerLevel extractionHost;
    private StructureCaptureExtractions.@Nullable Handle pendingExtractionHandle;
    private final ProgramStructureCaptureMonitor captureMonitor = new ProgramStructureCaptureMonitor();
    private long extractionDeadline;
    private final Map<UUID, ProgramStructureControl> issuedControls = new HashMap<>();
    @Override
    public @NonNull ProgramTargetResolver targetResolver() {
        return targets;
    }

    public ServerAeromanipProgramRuntime(ServerPlayer player) {
        this(player, 1.0f);
    }

    public ServerAeromanipProgramRuntime(ServerPlayer player, float costMultiplier) {
        this.player = Objects.requireNonNull(player, "player");
        this.costMultiplier = requireCostMultiplier(costMultiplier);
        targets = new ServerProgramTargetResolver(player, AeromanipProgramNodeCatalog.AEROMANIP, MAX_QUERY_RESULTS);
        actionReach = ProgramReach.action(player, AeromanipProgramNodeCatalog.AEROMANIP);
        subLevelControls = new SubLevelProgramControl(player, runtimeToken, actionReach);
        orientationControls = new ProgramOrientationControl(player, actionReach, this::validateOrientationControl);
        groupControls = new org.academy.internal.common.ability.program.ServerStructureGroupControl(player, actionReach, Skills.HIGH_SPEED_JET.get(),
                (STRUCTURE_CONTROL_COST + STRUCTURE_MOVE_COST) * costMultiplier,
                () -> requireCasterReady(Skills.HIGH_SPEED_JET.get()), reference -> org.academy.internal.common.ability.program.ServerStructureGroupControl.jetRejection(player, reference), reference -> org.academy.internal.common.ability.program.ServerStructureGroupMovement.Profile.jet());
    }

    @Override
    public @NonNull Object caster() {
        return targets.caster();
    }

    @Override
    public @NonNull Optional<Object> lookTarget() {
        return targets.lookTarget();
    }

    @Override
    public @NonNull Optional<ProgramBlockPosition> lookBlockTarget() {
        return targets.lookBlockTarget();
    }

    @Override
    public ProgramActionTransaction.ProgramAction airflowPush(
            Object entityReference,
            ProgramDirection direction,
            float power
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;
            private Vec3 normalizedDirection;
            private double forceMultiplier;

            @Override
            public void validate() {
                requireCasterReady(Skills.PNEUMATIC_GRASP.get());
                target = requirePushTarget(entityReference, pushRange(power));
                normalizedDirection = vector(direction);
                forceMultiplier = requireForceMultiplier(target);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                var skill = Skills.PNEUMATIC_GRASP.get();
                requireCasterReady(skill);
                target = requirePushTarget(entityReference, pushRange(power));
                normalizedDirection = vector(direction);
                forceMultiplier = requireForceMultiplier(target);
                var previous = target.getDeltaMovement();
                charge(skill, airflowPushCost(power));
                EntityMotionGuard.runWithMotionSource(player, () ->
                        AeromanipTargeting.steerVelocity(
                                target,
                                normalizedDirection,
                                1.0,
                                airflowPushSpeed(power) * forceMultiplier
                        ));
                target.resetFallDistance();
                spawnPushEffect(target);
                return () -> restoreVelocity(target, previous);
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction pushVelocity(Object entityReference, ProgramDirection direction,
                                                                 double speed, float power) {
        if (!Double.isFinite(speed)) throw new IllegalArgumentException("Push speed must be finite");
        ProgramPowerScale.require(power);
        return () -> {
            var skill = Skills.PNEUMATIC_GRASP.get();
            requireCasterReady(skill);
            var target = requirePushTarget(entityReference, pushRange(power));
            if (speed == 0) return ProgramActionTransaction.Undo.NONE;
            var multiplier = requireForceMultiplier(target);
            var cap = airflowPushSpeed(power) * multiplier;
            var delta = vector(direction).scale(Math.clamp(speed / 20, -64, 64));
            var projection = entityReference instanceof ProgramProjection handle ? handle : null;
            if (projection == null && (target.level() != targets.level() || !actionReach.contains(target.position()))
                    && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                    && target.level() instanceof ServerLevel targetLevel) {
                projection = ProgramProjection.targetAny(player, targetLevel, target.position(), target);
                if (projection == null) throw ProgramProjection.unavailable();
            }
            var activeProjection = projection;
            var undo = StructureProgramActions.execute(player, skill, airflowPushCost(power) * costMultiplier,
                    () -> impulses.add(player, target, delta, cap, activeProjection), ignored -> true);
            target.resetFallDistance();
            spawnPushEffect(target);
            return undo;
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction vortexPull(ProgramWorldPosition position) {
        return () -> {
            requireCasterReady(Skills.VORTEX_PULL.get());
            var projection = actionReach.projection(position);
            if (!(projection == null
                    ? VortexPull.Server.pullAt(player, targets.requireSameDimensionPosition(position), costMultiplier, actionReach::contains)
                    : VortexPull.Server.pullProjected(player, projection, costMultiplier))) {
                throw new IllegalStateException("Vortex pull was rejected");
            }
            return ProgramActionTransaction.Undo.NONE;
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction adiabaticCompression(ProgramWorldPosition position, int ticks) {
        return () -> {
            requireCasterReady(Skills.ADIABATIC_COMPRESSION.get());
            var projection = actionReach.projection(position);
            var close = projection == null
                    ? AdiabaticCompression.Server.startAt(player, targets.requireSameDimensionPosition(position), ticks, actionReach::contains)
                    : AdiabaticCompression.Server.startProjected(player, projection, ticks);
            if (close == null) throw new IllegalStateException("Adiabatic compression was rejected");
            return close::run;
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction laminarCut(
            @Nullable ProgramWorldPosition origin,
            ProgramDirection direction,
            float power,
            AeromanipChargeTier chargeTier,
            float chargeCostMultiplier,
            @Nullable ProgramDirection planeDirection,
            AeromanipProgramNodeCatalog.BladePlaneMode planeMode
    ) {
        var projection = origin == null ? null : actionReach.projection(origin);
        return new ProgramActionTransaction.ProgramAction() {
            private Vec3 castOrigin;
            private Vec3 normalizedDirection;

            @Override
            public void validate() {
                requireCasterReady(Skills.LAMINAR_CUTTER.get());
                castOrigin = projection == null ? requireLaminarOrigin(origin) : projection.origin();
                normalizedDirection = vector(direction);
                requireChargeCostMultiplier(chargeCostMultiplier);
                requireBladePlane(normalizedDirection, planeDirection, planeMode, false);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                validate();
                var bladePlane = requireBladePlane(
                        normalizedDirection, planeDirection, planeMode, true);
                if (!LaminarCutter.Server.tryProgramCast(
                        player,
                        castOrigin,
                        normalizedDirection,
                        laminarRange(power),
                        laminarDamageScale(power),
                        laminarCost(power) * costMultiplier
                                * requireChargeCostMultiplier(chargeCostMultiplier),
                        chargeTier,
                        bladePlane,
                        ProgramPowerScale.costMultiplier(power), projection
                )) {
                    throw new IllegalStateException("Laminar Cutter program cast was rejected");
                }
                return ProgramActionTransaction.Undo.NONE;
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction placeTemporaryJetNozzle(
            Object targetReference,
            ProgramDirection direction,
            AeromanipProgramNodeCatalog.NozzleTargetType targetType
    ) {
        var initialProjection = targetReference instanceof ProgramProjection handle ? handle
                : targetReference instanceof ProgramBlockPosition block ? actionReach.projection(block.center()) : null;
        return new ProgramActionTransaction.ProgramAction() {
            private Vec3 normalizedDirection;
            private Object support;
            private @Nullable ProgramProjection activeProjection;

            @Override
            public void validate() {
                requireCasterReady(Skills.HIGH_SPEED_JET.get());
                normalizedDirection = normalizedVector(direction);
                activeProjection = initialProjection;
                if (activeProjection == null && targetType == AeromanipProgramNodeCatalog.NozzleTargetType.ENTITY
                        && targetReference instanceof Entity raw && raw.isAlive() && !raw.isRemoved()
                        && !(raw instanceof HighSpeedJetNozzle)
                        && (raw.level() != targets.level() || !actionReach.contains(raw.position()))
                        && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                        && raw.level() instanceof ServerLevel rawLevel) {
                    activeProjection = ProgramProjection.targetAny(player, rawLevel, raw.position(), raw);
                    if (activeProjection == null) throw ProgramProjection.unavailable();
                }
                support = activeProjection == null ? requireNozzleTarget(targetReference, targetType)
                        : targetType == AeromanipProgramNodeCatalog.NozzleTargetType.ENTITY
                        ? activeProjection.requireEntity(player) : activeProjection.requireBlock(player);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                validate();
                var nozzle = activeProjection != null ? HighSpeedJet.Server.placeProjectedNozzle(player, support,
                        normalizedDirection, costMultiplier, activeProjection)
                        : targetType == AeromanipProgramNodeCatalog.NozzleTargetType.ENTITY
                        ? HighSpeedJet.Server.placeTemporaryEntityNozzle(
                        player, (Entity) support, normalizedDirection, costMultiplier)
                        : HighSpeedJet.Server.placeTemporaryBlockNozzle(
                        player, (BlockPos) support, normalizedDirection, costMultiplier);
                return () -> {
                    if (!nozzle.isRemoved()) nozzle.discard();
                };
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction fireJets(int durationSeconds) {
        return new ProgramActionTransaction.ProgramAction() {
            private int durationTicks;

            @Override
            public void validate() {
                requireCasterReady(Skills.HIGH_SPEED_JET.get());
                durationTicks = requireJetDuration(durationSeconds);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                requireCasterReady(Skills.HIGH_SPEED_JET.get());
                durationTicks = requireJetDuration(durationSeconds);
                var previousTicks = new LinkedHashMap<HighSpeedJetNozzle, Integer>();
                var seen = new java.util.LinkedHashSet<HighSpeedJetNozzle>(actionReach.resolve().entities(player, HighSpeedJetNozzle.class,
                        Double.POSITIVE_INFINITY, nozzle -> !nozzle.isRemoved() && nozzle.isOwnedBy(player)));
                seen.addAll(HighSpeedJet.Server.projectedNozzles(player));
                if (org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)) {
                    seen.addAll(org.academy.internal.common.ability.program.ProgramProjectionIndex.ownedNozzles(
                            targets.level(), player));
                }
                var nozzles = new java.util.ArrayList<>(seen);
                for (var nozzle : nozzles) {
                    previousTicks.put(nozzle, nozzle.activeTicks());
                }
                var activated = HighSpeedJet.Server.activateOwnedNozzles(
                        player, durationTicks, costMultiplier, nozzles);
                return () -> activated.forEach(nozzle -> {
                    if (!nozzle.isRemoved()) {
                        nozzle.restoreActiveTicks(previousTicks.getOrDefault(nozzle, 0));
                    }
                });
            }
        };
    }

    @Override
    public int ownedJetNozzleCount(
            ProgramWorldPosition center,
            double radius,
            @Nullable ProgramDirection direction
    ) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        var reach = ProgramReach.query(player, AeromanipProgramNodeCatalog.AEROMANIP);
        var area = reach.resolve();
        if (!Double.isFinite(radius) || radius < 1.0) {
            throw new IllegalArgumentException("Invalid query radius");
        }
        if (org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)) {
            var point = ProgramProjection.requirePoint(player, center);
            var level = point.level();
            var origin = point.origin();
            var forward = direction == null ? null : normalizedVector(direction);
            var radiusSq = radius >= 1.0E150 ? Double.POSITIVE_INFINITY : radius * radius;
            var matched = new java.util.LinkedHashSet<UUID>();
            for (var nozzle : org.academy.internal.common.ability.program.ProgramProjectionIndex.ownedNozzles(level, player)) {
                if (!nozzle.isEntityMounted()
                        && nozzle.position().distanceToSqr(origin) <= radiusSq
                        && (forward == null || nozzle.direction().dot(forward) > 0)) {
                    matched.add(nozzle.getUUID());
                }
            }
            for (var nozzle : HighSpeedJet.Server.projectedNozzles(player)) {
                if (!nozzle.isRemoved() && nozzle.level() == level && !nozzle.isEntityMounted()
                        && nozzle.position().distanceToSqr(origin) <= radiusSq
                        && (forward == null || nozzle.direction().dot(forward) > 0)) {
                    matched.add(nozzle.getUUID());
                }
            }
            return matched.size();
        }
        var handle = reach.projection(center);
        if (handle != null) {
            var forward = direction == null ? null : normalizedVector(direction);
            return (int) HighSpeedJet.Server.projectedNozzles(player).stream()
                    .filter(nozzle -> nozzle.level() == handle.level()
                            && nozzle.position().distanceToSqr(handle.origin()) <= radius * radius
                            && (forward == null || nozzle.direction().dot(forward) > 0)).count();
        }
        var resolvedCenter = targets.requireLocalPosition(center);
        return HighSpeedJetStructureService.countOwnedNozzles(
                player,
                resolvedCenter,
                Math.min(radius, area.maximumRadius()),
                direction == null ? null : normalizedVector(direction), area
        );
    }

    @Override
    public ProgramActionTransaction.ProgramAction launchBlockStructure(
            ProgramBlockPosition seedReference,
            ProgramDirection direction,
            AeromanipProgramNodeCatalog.BlockStructureLaunchConfiguration configuration
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private BlockPos seed;
            private Vec3 launchDirection;

            @Override
            public void validate() {
                requireCasterReady(Skills.HIGH_SPEED_JET.get());
                seed = requireLaunchSeed(seedReference);
                launchDirection = normalizedVector(direction);
                Objects.requireNonNull(configuration, "configuration");
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                requireCasterReady(Skills.HIGH_SPEED_JET.get());
                seed = requireLaunchSeed(seedReference);
                launchDirection = normalizedVector(direction);
                var launched = HighSpeedJetStructureService.launch(
                        player,
                        new HighSpeedJetStructureService.LaunchRequest(
                                seed,
                                null,
                                launchDirection,
                                configuration.structureRadius(),
                                configuration.power(),
                                configuration.duration() * 20,
                                configuration.restoreWhenSettled()
                        ),
                        costMultiplier
                ).orElseThrow(() -> new IllegalStateException(
                        "Block structure launch was rejected"));
                return launched::close;
            }
        };
    }

    @Override
    public StructureOperation extractStructure(ProgramBlockPosition host, int radius, int budget) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        if (pendingExtraction == null && pendingCaptureOperation == null) {
            var seed = requireLaunchSeed(host);
            var result = StructureProgramActions.execute(player, Skills.HIGH_SPEED_JET.get(),
                STRUCTURE_EXTRACT_COST * costMultiplier,
                () -> HighSpeedJetStructureService.programExtract(player, seed, radius, budget),
                value -> value.status() == HighSpeedJetStructureService.ProgramStatus.COMPLETED
                            || value.status() == HighSpeedJetStructureService.ProgramStatus.PENDING);
            if (result.status() != HighSpeedJetStructureService.ProgramStatus.COMPLETED
                    && result.status() != HighSpeedJetStructureService.ProgramStatus.PENDING) {
                return StructureOperation.result(operationResult(result));
            }
            pendingExtraction = HighSpeedJetStructureService.diagnostic(player)
                    .map(state -> state.reference()).orElse(null);
            pendingCaptureOperation = HighSpeedJetStructureService.pendingProgramCapture(player).orElse(null);
            captureMonitor.track(Optional.ofNullable(pendingCaptureOperation));
            extractionHost = (ServerLevel) player.level();
            extractionDeadline = player.level().getGameTime() + (StructureCaptureExtractions.enabled() ? 800 : 400);
            if (pendingExtraction == null && pendingCaptureOperation == null) {
                clearPendingExtraction(true);
                return StructureOperation.rejected("capture_session_unavailable");
            }
        }
        if (extractionHost != player.level()) {
            clearPendingExtraction(true);
            return StructureOperation.rejected("capture_host_changed");
        }
        var captureFailure = captureMonitor.pollFailure(id -> StructureCaptureExtractions.poll(extractionHost, player, id));
        if (captureFailure.isPresent()) {
            clearPendingExtraction(true);
            return StructureOperation.result(captureFailure.get());
        }
        var state = HighSpeedJetStructureService.diagnostic(player).orElse(null);
        if (state == null || pendingExtraction != null && !pendingExtraction.equals(state.reference())
                || player.level().getGameTime() > extractionDeadline) {
            clearPendingExtraction(true);
            return StructureOperation.rejected("capture_session_ended");
        }
        if (state.reference() == null) {
            return StructureOperation.result(ProgramStructureOperationResult.pending("capture_preparing"));
        }
        pendingExtraction = state.reference();
        if (pendingExtractionHandle == null) pendingExtractionHandle = StructureCaptureExtractions
                .owned(player, pendingExtraction).orElse(null);
        var reference = pendingExtraction;
        if (state.stage() == HighSpeedJetStructureService.Stage.CAPTURING
                || org.academy.api.common.structure.StructureDynamics.motion(
                        (ServerLevel) player.level(), reference).isEmpty()) {
            return StructureOperation.result(ProgramStructureOperationResult.pending("capture_pending"));
        }
        var extraction = ProgramStructureExtraction.poll(player, reference);
        if (extraction.status() == ProgramStructureOperationResult.Status.PENDING) {
            return StructureOperation.result(extraction);
        }
        if (extraction.status() != ProgramStructureOperationResult.Status.COMPLETED) {
            clearPendingExtraction(true);
            return StructureOperation.result(extraction);
        }
        clearPendingExtraction(false);
        return StructureOperation.structure(programReference(reference),
                ProgramStructureOperationResult.completed("committed", reference));
    }

    @Override
    public StructureOperation controlStructure(ProgramStructureReference structure) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        Objects.requireNonNull(structure, "structure");
        if (SubLevelStructureRefs.isSubLevel(structure.reference())) {
            return StructureProgramActions.execute(player, Skills.HIGH_SPEED_JET.get(),
                    STRUCTURE_CONTROL_COST * costMultiplier,
                    () -> controlSubLevelStructure(structure),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        var result = StructureProgramActions.execute(player, Skills.HIGH_SPEED_JET.get(),
                STRUCTURE_CONTROL_COST * costMultiplier,
                () -> HighSpeedJetStructureService.programControl(
                player, structure.reference(), structure.runtimeId()),
                value -> value.status() == HighSpeedJetStructureService.ProgramStatus.COMPLETED);
        if (result.status() != HighSpeedJetStructureService.ProgramStatus.COMPLETED) {
            return StructureOperation.result(operationResult(result));
        }
        var session = HighSpeedJetStructureService.programSession(player).orElse(null);
        if (session == null || !session.reference().equals(structure.reference())) {
            return StructureOperation.rejected("control_session_unavailable");
        }
        var token = new ProgramStructureControl(structure.reference(), structure.runtimeId(),
                session.controllerId(), player.getUUID(), runtimeToken);
        issuedControls.put(token.controlId(), token);
        return StructureOperation.control(token,
                ProgramStructureOperationResult.completed(result.detail(), structure.reference()));
    }

    @Override
    public void closeStructureControls() {
        for (var control : java.util.List.copyOf(issuedControls.values())) releaseStructure(control);
        issuedControls.clear();
    }

    @Override
    public @NonNull ProgramStructureOperationResult finishStructureMovement(@NonNull ProgramStructureControl control) {
        var status = structureControlStatus(control);
        if (status.status() != ProgramStructureOperationResult.Status.COMPLETED) return status;
        if (SubLevelStructureRefs.isSubLevel(control.reference())) return subLevelControls.stopMovement(control);
        return operationResult(HighSpeedJetStructureService.programStopMove(player, control.reference(), control.controlId()));
    }

    @Override
    public @NonNull ProgramStructureOperationResult structureControlStatus(@NonNull ProgramStructureControl control) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        var rejection = validateControl(control);
        return rejection == null ? org.academy.internal.common.ability.program.ProgramStructureControlChecks.inspect(player, control, actionReach)
                : ProgramStructureOperationResult.rejected(rejection);
    }

    @Override
    public StructureOperation moveStructure(ProgramStructureControl control,
                                            @Nullable ProgramWorldPosition target,
                                            @Nullable ProgramStructureAnchor anchor,
                                            double seconds) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        var rejection = validateControl(control);
        if (rejection != null) return StructureOperation.rejected(rejection);
        if (SubLevelStructureRefs.isSubLevel(control.reference())) {
            return StructureProgramActions.execute(player, Skills.HIGH_SPEED_JET.get(),
                    STRUCTURE_MOVE_COST * costMultiplier,
                    () -> moveSubLevelStructure(control, target, anchor, seconds),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        if (!Double.isFinite(seconds) || seconds < 0.1 || seconds > MAXIMUM_MOVE_SECONDS) {
            return StructureOperation.rejected("invalid_duration");
        }
        if (anchor != null && resolveAnchorWorld(control, anchor) == null) {
            return StructureOperation.rejected("anchor_unavailable");
        }
        Vec3 destination = null;
        if (target != null) {
            destination = targets.requireSameDimensionPosition(target);
            if (!actionReach.permitsPoint(targets.level(), destination)) {
                return StructureOperation.rejected("target_out_of_range");
            }
        }
        var moveTarget = destination;
        var result = StructureProgramActions.execute(player, Skills.HIGH_SPEED_JET.get(),
                STRUCTURE_MOVE_COST * costMultiplier,
                () -> HighSpeedJetStructureService.programMove(player, control.reference(),
                control.controlId(), moveTarget,
                anchor == null ? null : anchor.localPosition(),
                (long) Math.ceil(seconds * 20.0)),
                value -> value.status() == HighSpeedJetStructureService.ProgramStatus.COMPLETED);
        return StructureOperation.result(operationResult(result));
    }

    @Override
    public StructureOperation rotateStructure(ProgramStructureControl control,
                                              @Nullable ProgramStructurePose pose) {
        return StructureOperation.result(rotateOrientation(control, pose).result());
    }

    @Override
    public @NonNull Operation rotateOrientation(@NonNull ProgramStructureControl control, @Nullable ProgramStructurePose pose) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        return orientationControls.rotate(control, pose, Skills.HIGH_SPEED_JET.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation resetOrientation(@NonNull ProgramStructureControl control, @NonNull ResetRequest request) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        return orientationControls.reset(control, request, Skills.HIGH_SPEED_JET.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation spinStructure(@NonNull ProgramStructureControl control, @NonNull SpinRequest request) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        return orientationControls.spin(control, request, Skills.HIGH_SPEED_JET.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation orientationStatus(@NonNull ProgramStructureControl control, @NonNull UUID operationId) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        return orientationControls.status(control, operationId);
    }

    @Override public @NonNull Optional<ProgramVector> defaultStructureDisplacement() {
        var look = player.getLookAngle().scale(3);
        return java.util.Optional.of(new ProgramVector(look.x, look.y, look.z));
    }

    @Override public @NonNull Operation moveStructures(@NonNull List<ProgramStructureReference> structures, @NonNull ProgramStructureMoveRequest request) {
        return groupControls.moveStructures(structures, request);
    }

    @Override public @NonNull Operation rotateStructures(@NonNull List<ProgramStructureReference> structures, @NonNull ProgramStructurePose pose) {
        return groupControls.rotateStructures(structures, pose);
    }
    @Override public @NonNull Operation resetStructures(@NonNull List<ProgramStructureReference> structures, @NonNull ResetRequest request) {
        return groupControls.resetStructures(structures, request);
    }
    @Override public @NonNull Operation spinStructures(@NonNull List<ProgramStructureReference> structures, @NonNull SpinRequest request) {
        return groupControls.spinStructures(structures, request);
    }
    @Override public @NonNull Operation structureGroupStatus(@NonNull UUID receipt) { return groupControls.structureGroupStatus(receipt); }
    @Override public void closeStructureGroups() { groupControls.closeStructureGroups(); }

    @Override
    public void closeOrientationCommands() {
        orientationControls.close();
        clearPendingExtraction(true);
    }

    private void clearPendingExtraction(boolean cancel) {
        if (cancel) {
            if (pendingCaptureOperation != null) {
                HighSpeedJetStructureService.cancelProgramCapture(player, pendingCaptureOperation);
                if (extractionHost != null) StructureCaptureExtractions.cancel(extractionHost, player, pendingCaptureOperation);
            }
            if (pendingExtractionHandle != null) StructureCaptureExtractions.release(pendingExtractionHandle);
        }
        pendingExtraction = null;
        pendingCaptureOperation = null;
        extractionHost = null;
        pendingExtractionHandle = null;
        captureMonitor.track(Optional.empty());
    }

    @Override
    public StructureOperation launchStructure(ProgramStructureControl control,
                                              ProgramDirection direction,
                                              float power,
                                              double seconds) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        var rejection = validateControl(control);
        if (rejection != null) return StructureOperation.rejected(rejection);
        if (!Double.isFinite(seconds) || seconds < 0.1 || seconds > MAXIMUM_LAUNCH_SECONDS) {
            return StructureOperation.rejected("invalid_duration");
        }
        if (SubLevelStructureRefs.isSubLevel(control.reference())) {
            return StructureProgramActions.execute(player, Skills.HIGH_SPEED_JET.get(),
                    STRUCTURE_LAUNCH_COST * costMultiplier,
                    () -> launchSubLevelStructure(control, direction, power),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        var normalized = normalizedVector(direction);
        var result = StructureProgramActions.execute(player, Skills.HIGH_SPEED_JET.get(),
                STRUCTURE_LAUNCH_COST * costMultiplier,
                () -> HighSpeedJetStructureService.programLaunch(player, control.reference(),
                control.controlId(), normalized, power, (long) Math.ceil(seconds * 20.0)),
                value -> value.status() == HighSpeedJetStructureService.ProgramStatus.COMPLETED);
        return StructureOperation.result(operationResult(result));
    }

    @Override
    public StructureOperation releaseStructure(ProgramStructureControl control) {
        var rejection = validateControl(control);
        if (rejection != null) return StructureOperation.rejected(rejection);
        orientationControls.cancel(control);
        if (SubLevelStructureRefs.isSubLevel(control.reference())) {
            return StructureOperation.result(subLevelControls.release(control));
        }
        var result = HighSpeedJetStructureService.programRelease(
                player, control.reference(), control.controlId());
        return StructureOperation.result(operationResult(result));
    }

    @Override
    public StructureOperation staticizeStructure(ProgramStructureReference structure,
                                                 @Nullable ProgramBlockPosition target) {
        requireCasterReady(Skills.HIGH_SPEED_JET.get());
        Objects.requireNonNull(structure, "structure");
        if (SubLevelStructureRefs.isSubLevel(structure.reference())) {
            return StructureOperation.result(subLevelControls.staticize(structure, target));
        }
        var cells = HighSpeedJetStructureService.programSession(player)
                .filter(session -> session.reference().equals(structure.reference()))
                .map(HighSpeedJetStructureService.Session::capturedCells)
                .orElse(List.of());
        return StructureOperation.result(StructureStaticizationRunner.staticize(
                player, structure, target, cells));
    }

    private StructureOperation controlSubLevelStructure(ProgramStructureReference structure) {
        if (!subLevelControls.hasJetNozzles(structure)) return StructureOperation.rejected("support_unresolved");
        var acquisition = subLevelControls.acquire(structure);
        if (acquisition.control() == null) return StructureOperation.result(acquisition.result());
        issuedControls.put(acquisition.control().controlId(), acquisition.control());
        return StructureOperation.control(acquisition.control(), acquisition.result());
    }

    private StructureOperation launchSubLevelStructure(ProgramStructureControl control,
                                                       ProgramDirection direction, float power) {
        var speed = org.academy.api.common.ability.aeromanip.JetStructureControl.maximumSpeed(
                ProgramPowerScale.require(power));
        return StructureOperation.result(subLevelControls.launch(control, normalizedVector(direction), speed));
    }

    private StructureOperation moveSubLevelStructure(ProgramStructureControl control,
                                                      @Nullable ProgramWorldPosition target,
                                                      @Nullable ProgramStructureAnchor anchor,
                                                      double seconds) {
        return StructureOperation.result(subLevelControls.moveJet(control, target, anchor, seconds));
    }

    @Override
    public @NonNull Optional<ProgramWorldPosition> positionOf(@NonNull Object entityReference) {
        if (entityReference instanceof ProgramProjection handle) {
            var pos = handle.requireEntity(player).position();
            return Optional.of(new ProgramWorldPosition(handle.level().dimension().identifier(), pos.x, pos.y, pos.z));
        }
        return targets.positionOf(entityReference);
    }

    @Override
    public @NonNull Optional<ProgramDirection> lookDirectionOf(@NonNull Object entityReference) {
        return targets.lookDirectionOf(entityReference);
    }

    @Override
    public @NonNull List<?> entitiesAround(@NonNull ProgramWorldPosition center, double radius) {
        return targets.entitiesAround(center, radius);
    }

    @Override
    public @NonNull Optional<ProgramBlockPosition> raycastBlock(
            @NonNull ProgramWorldPosition origin,
            @NonNull ProgramDirection direction,
            double maximumDistance
    ) {
        return targets.raycastBlock(origin, direction, maximumDistance);
    }

    @Override
    public @NonNull Optional<Object> raycastEntity(
            @NonNull ProgramWorldPosition origin,
            @NonNull ProgramDirection direction,
            double maximumDistance
    ) {
        return targets.raycastEntity(origin, direction, maximumDistance);
    }

    private Entity requirePushTarget(Object value, double range) {
        var projection = value instanceof ProgramProjection handle ? handle : null;
        if (projection != null) {
            value = projection.requireEntity(player);
        } else if (value instanceof Entity raw && raw.isAlive() && !raw.isRemoved()
                && (raw.level() != targets.level() || !actionReach.contains(raw.position()))
                && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                && raw.level() instanceof ServerLevel rawLevel) {
            projection = ProgramProjection.targetAny(player, rawLevel, raw.position(), raw);
            if (projection == null) throw ProgramProjection.unavailable();
        }
        if (!(value instanceof Entity entity)
                || projection == null && !targets.sameUsableLevel(entity)
                || (entity != player && (!AeromanipTargeting.canAffectNegatively(player, entity)
                || AeromanipTargeting.isBoss(entity)))) {
            throw new IllegalArgumentException("Entity cannot be pushed by this program");
        }
        if (projection == null && !actionReach.contains(entity.position())) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, "entity", Double.toString(actionReach.playerRadius()));
        }
        if (!EntityMotionGuard.canApplyMotionFrom(player, entity)) {
            throw new IllegalArgumentException("Entity rejected forced airflow movement");
        }
        return entity;
    }

    private double requireForceMultiplier(Entity target) {
        if (target == player) return 1.0;
        var multiplier = AeromanipTargeting.forceMultiplier(player, target);
        if (!Double.isFinite(multiplier) || multiplier <= 0.0) {
            throw new IllegalArgumentException("Airflow has no permitted force for this target");
        }
        return multiplier;
    }

    private void requireCasterReady(Skill skill) {
        if (!player.isAlive()
                || player.hasDisconnected()
                || player.isSpectator()
                || !skill.isEnabled(player)) {
            throw new IllegalStateException("Required Aeromanip skill is unavailable");
        }
    }

    private void charge(Skill skill, float cost) {
        var adjusted = cost * costMultiplier;
        if (!AbilitySystemServer.getSystem(player)
                .tryTimedOccupation(player, adjusted, skill)) {
            throw new IllegalStateException("Insufficient CP for Aeromanip program action");
        }
    }

    private static float requireCostMultiplier(float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier <= 0.0f) {
            throw new IllegalArgumentException("Program cost multiplier must be positive");
        }
        return multiplier;
    }

    private static float requireChargeCostMultiplier(float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier < 1.0f || multiplier > 2.0f) {
            throw new IllegalArgumentException(
                    "Laminar charge cost multiplier must be between 1 and 2");
        }
        return multiplier;
    }

    private Vec3 requireLaminarOrigin(@Nullable ProgramWorldPosition origin) {
        var value = origin == null ? player.getEyePosition() : targets.requireSameDimensionPosition(origin);
        if (!actionReach.contains(value)) {
            throw new IllegalArgumentException("Laminar Cut origin is outside program range");
        }
        return value;
    }

    private @Nullable Vec3 requireBladePlane(
            Vec3 attackDirection,
            @Nullable ProgramDirection requestedDirection,
            AeromanipProgramNodeCatalog.BladePlaneMode mode,
            boolean resolveRandom
    ) {
        Objects.requireNonNull(mode, "mode");
        if (mode == AeromanipProgramNodeCatalog.BladePlaneMode.DISABLED) return null;
        if (mode == AeromanipProgramNodeCatalog.BladePlaneMode.DIRECTION) {
            if (requestedDirection == null) {
                throw new IllegalArgumentException(
                        "Laminar Cut plane direction is required");
            }
            var value = normalizedVector(requestedDirection);
            if (value.subtract(attackDirection.scale(value.dot(attackDirection)))
                    .lengthSqr() <= 1.0e-8) {
                throw new ProgramActionFailure(
                        ProgramVmDiagnostic.LAMINAR_PLANE_PARALLEL,
                        "plane_direction", null);
            }
            return value;
        }
        if (!resolveRandom) return null;
        var right = LaminarCutter.Server.bladeRight(attackDirection);
        var normal = attackDirection.cross(right).normalize();
        var angle = player.getRandom().nextDouble() * Math.PI * 2.0;
        return right.scale(Math.cos(angle)).add(normal.scale(Math.sin(angle)));
    }

    private void spawnPushEffect(Entity target) {
        var center = target.getBoundingBox().getCenter();
        AeromanipVfx.burst((ServerLevel) target.level(), center,
                Math.max(0.35, target.getBbWidth() * 0.55));
    }

    private static void restoreVelocity(Entity entity, Vec3 velocity) {
        if (entity == null || entity.isRemoved()) return;
        EntityMotionGuard.runInternalCorrection(
                entity,
                () -> entity.setDeltaMovement(velocity)
        );
        entity.hurtMarked = true;
        if (entity instanceof ServerPlayer targetPlayer) {
            targetPlayer.connection.send(new ClientboundSetEntityMotionPacket(targetPlayer));
        }
    }

    private static Vec3 vector(ProgramDirection direction) {
        Objects.requireNonNull(direction, "direction");
        return new Vec3(direction.x(), direction.y(), direction.z());
    }

    private Object requireNozzleTarget(
            Object targetReference,
            AeromanipProgramNodeCatalog.NozzleTargetType targetType
    ) {
        Objects.requireNonNull(targetType, "targetType");
        if (targetType == AeromanipProgramNodeCatalog.NozzleTargetType.ENTITY) {
            if (!(targetReference instanceof Entity entity)
                    || !targets.sameUsableLevel(entity)
                    || entity instanceof HighSpeedJetNozzle
                    || !actionReach.contains(entity.position())) {
                throw new IllegalArgumentException(
                        "Entity cannot support a temporary jet nozzle");
            }
            return entity;
        }
        if (!(targetReference instanceof ProgramBlockPosition block)) {
            throw new IllegalArgumentException("Temporary nozzle block target is invalid");
        }
        var center = targets.requireSameDimensionPosition(new ProgramWorldPosition(
                block.dimension(), block.x() + 0.5, block.y() + 0.5, block.z() + 0.5));
        if (!actionReach.contains(center)) {
            throw new IllegalArgumentException("Temporary nozzle block is outside program range");
        }
        var pos = new BlockPos(block.x(), block.y(), block.z());
        if (!targets.level().hasChunkAt(pos)) {
            throw new IllegalArgumentException("Temporary nozzle block is not loaded");
        }
        return pos;
    }

    private BlockPos requireLaunchSeed(ProgramBlockPosition block) {
        if (block == null) {
            throw new IllegalArgumentException("Block structure seed is missing");
        }
        var center = targets.requireSameDimensionPosition(new ProgramWorldPosition(
                block.dimension(), block.x() + 0.5, block.y() + 0.5, block.z() + 0.5));
        if (!actionReach.permitsPoint(targets.level(), center)) {
            throw new IllegalArgumentException("Block structure seed is outside program range");
        }
        var position = new BlockPos(block.x(), block.y(), block.z());
        if (!targets.level().hasChunkAt(position)
                || !targets.level().isInWorldBounds(position)) {
            throw new IllegalArgumentException("Block structure seed is unavailable");
        }
        return position;
    }

    private static int requireJetDuration(int durationSeconds) {
        if (durationSeconds < 1 || durationSeconds > 60) {
            throw new IllegalArgumentException("Jet duration must be between 1 and 60 seconds");
        }
        return durationSeconds * 20;
    }

    private ProgramStructureReference programReference(StructureRef reference) {
        var handle = StructureSpaces.resolve(targets.level().getServer(), reference).orElseThrow(() ->
                new IllegalStateException("Committed structure handle is unavailable"));
        return new ProgramStructureReference(reference, handle.runtimeId());
    }

    private static ProgramStructureOperationResult operationResult(
            HighSpeedJetStructureService.ProgramResult result) {
        return switch (result.status()) {
            case COMPLETED -> result.reference() == null
                    ? ProgramStructureOperationResult.completed(result.detail())
                    : ProgramStructureOperationResult.completed(result.detail(), result.reference());
            case PENDING -> ProgramStructureOperationResult.pending(result.detail());
            case REJECTED -> ProgramStructureOperationResult.rejected(result.detail());
            case UNAVAILABLE -> ProgramStructureOperationResult.unavailable(result.detail());
        };
    }

    private @Nullable String validateOrientationControl(ProgramStructureControl control) {
        var rejection = validateControl(control);
        if (rejection != null) return rejection;
        return SubLevelStructureRefs.isSubLevel(control.reference()) ? subLevelControls.validate(control) : null;
    }

    private @Nullable String validateControl(ProgramStructureControl control) {
        if (control == null) return "missing_structure_control";
        if (!control.actorId().equals(player.getUUID())) return "control_actor_mismatch";
        if (!control.runtimeToken().equals(runtimeToken)) return "control_runtime_expired";
        var issued = issuedControls.get(control.controlId());
        if (issued == null || !issued.equals(control)) return "control_token_stale";
        return null;
    }

    /** World point of an explicit local anchor; an unloaded or replaced epoch is rejected. */
    private @Nullable Vec3 resolveAnchorWorld(ProgramStructureControl control,
                                              ProgramStructureAnchor anchor) {
        if (!anchor.structure().reference().equals(control.reference())
                || !anchor.structure().runtimeId().equals(control.structureRuntimeId())) {
            return null;
        }
        var state = StructureDynamics.motion(targets.level(), control.reference()).orElse(null);
        if (state == null) return null;
        return state.pose().localToWorldPoint(Vec3.atCenterOf(anchor.localPosition()));
    }

    private static Vec3 normalizedVector(ProgramDirection direction) {
        var value = vector(direction);
        if (!Double.isFinite(value.x)
                || !Double.isFinite(value.y)
                || !Double.isFinite(value.z)
                || value.lengthSqr() <= 1.0e-12) {
            throw new IllegalArgumentException("Direction is invalid");
        }
        return value.normalize();
    }

    private static double pushRange(float power) {
        ProgramPowerScale.require(power);
        return MAX_ACTION_RANGE;
    }

    private static double airflowPushSpeed(float power) {
        return ProgramPowerScale.interpolate(power, 0.45, 0.85, 1.35);
    }

    private static float airflowPushCost(float power) {
        return ProgramPowerScale.cost(10.0f, power);
    }

    private static float laminarRange(float power) {
        ProgramPowerScale.require(power);
        return 32.0f;
    }

    private static float laminarDamageScale(float power) {
        return ProgramPowerScale.damageMultiplier(power);
    }

    private static float laminarCost(float power) {
        return ProgramPowerScale.cost(20.0f, power);
    }
}
