package org.academy.internal.common.ability.electromaster.program;

import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.ability.program.ProgramStructureMoveRequest;
import org.academy.api.server.ability.AbilityCastPresentation;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramStructureControl;
import org.academy.api.common.ability.program.ProgramStructureOperationResult;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.upgrade.StructureCaptureExtractions;
import org.academy.internal.common.ability.program.ProgramStructureExtraction;
import org.academy.api.common.structure.StructureSpaces;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.ability.electromaster.MagneticImbuement;
import org.academy.api.server.ability.electromaster.MagneticTransfer;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.electromaster.arc.ElectromasterArcEffects;
import org.academy.internal.common.ability.electromaster.magnet.MagneticStructureService;
import org.academy.internal.common.ability.electromaster.skills.lv1.ArcGenerate;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentRecharge;
import org.academy.internal.common.ability.electromaster.skills.lv3.MagnetManipulation;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramActionFailure;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.ProgramStructureCaptureMonitor;
import org.academy.internal.common.ability.program.StructureProgramActions;
import org.academy.internal.common.ability.program.SubLevelProgramControl;
import org.academy.internal.common.ability.program.ProgramOrientationControl;
import org.academy.internal.common.ability.program.StructureStaticizationRunner;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;
import org.academy.internal.common.util.EnergyChargeHelper;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Supplier;

/**
 * Authoritative Minecraft-server adapter for Electromaster programs.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ServerElectromasterProgramRuntime implements ElectromasterProgramRuntime, ForwardingProgramTargetResolver {
    private final org.academy.internal.common.ability.program.ProgramImpulseAccumulator impulses =
            new org.academy.internal.common.ability.program.ProgramImpulseAccumulator();
    public static final double MAX_QUERY_RANGE = AbilityProgramSpatialRanges.forCategory(
            ElectromasterProgramNodeCatalog.ELECTROMASTER).queryRange();
    public static final double MAX_ACTION_RANGE = AbilityProgramSpatialRanges.forCategory(
            ElectromasterProgramNodeCatalog.ELECTROMASTER).actionRange();
    public static final int MAX_QUERY_RESULTS = ProgramFactor.Collection.MAX_MEMBERS;
    private static final float STRUCTURE_EXTRACT_COST = 30.0f;
    private static final float STRUCTURE_CONTROL_COST = 10.0f;
    private static final float STRUCTURE_MOVE_COST = 5.0f;
    private static final float STRUCTURE_LAUNCH_COST = 15.0f;
    private static final double MAXIMUM_MOVE_SECONDS = 10.0;
    private static final Map<UUID, Map<String, Entity>> CONTROLLED = new HashMap<>();
    private static final Map<UUID, ControlDestination> CONTROL_DESTINATIONS = new HashMap<>();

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
    private boolean pendingForceMagnetize;
    private AbilityResourceAccount.@Nullable Debit pendingMagnetizationPayment;
    private long extractionDeadline;
    private final Map<UUID, ProgramStructureControl> issuedControls = new HashMap<>();
    @Override
    public @NonNull ProgramTargetResolver targetResolver() {
        return targets;
    }

    public ServerElectromasterProgramRuntime(ServerPlayer player) {
        this(player, 1.0f);
    }

    public ServerElectromasterProgramRuntime(ServerPlayer player, float costMultiplier) {
        this.player = Objects.requireNonNull(player, "player");
        this.costMultiplier = requireCostMultiplier(costMultiplier);
        targets = new ServerProgramTargetResolver(player, ElectromasterProgramNodeCatalog.ELECTROMASTER, MAX_QUERY_RESULTS);
        actionReach = ProgramReach.action(player, ElectromasterProgramNodeCatalog.ELECTROMASTER);
        subLevelControls = new SubLevelProgramControl(player, runtimeToken, actionReach);
        orientationControls = new ProgramOrientationControl(player, actionReach, this::validateOrientationControl);
        groupControls = new org.academy.internal.common.ability.program.ServerStructureGroupControl(player, actionReach, Skills.MAGNET_MANIPULATION.get(),
                (STRUCTURE_CONTROL_COST + STRUCTURE_MOVE_COST) * costMultiplier,
                () -> requireCasterReady(Skills.MAGNET_MANIPULATION.get()), reference -> SubLevelStructureRefs.isSubLevel(reference.reference())
                        ? (subLevelControls.hasMagneticParticipation(reference) ? null : "no_magnetic_participation")
                        : org.academy.internal.common.ability.program.ServerStructureGroupControl.magneticRejection(player, reference), reference -> org.academy.internal.common.ability.program.ServerStructureGroupMovement.Profile.magnetic(
                        SubLevelStructureRefs.isSubLevel(reference.reference()) ? subLevelControls.magneticParticipationFactor(reference)
                                : org.academy.internal.common.ability.program.ServerStructureGroupMovement.magneticParticipation(player, reference)));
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
    public ProgramActionTransaction.ProgramAction arcDischarge(
            Object entityReference,
            float power
    ) {
        return arcDischargeFrom(player, entityReference, power);
    }

    @Override
    public ProgramActionTransaction.ProgramAction arcDischargeFrom(Object origin, Object entityReference, float power) {
        var initialProjection = entityReference instanceof ProgramProjection handle ? handle : null;
        return new ProgramActionTransaction.ProgramAction() {
            private LivingEntity target;
            private Vec3 start;
            private @Nullable ProgramProjection activeProjection;

            @Override
            public void validate() {
                requireCasterReady(Skills.ARC_GENERATE.get());
                var canProject = org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player);
                activeProjection = initialProjection;
                if (activeProjection == null && canProject && entityReference instanceof LivingEntity rawLiving
                        && rawLiving.isAlive() && !rawLiving.isRemoved()
                        && (rawLiving.level() != targets.level() || !actionReach.contains(rawLiving.position()))
                        && rawLiving.level() instanceof ServerLevel targetLevel) {
                    activeProjection = ProgramProjection.target(player, targetLevel, rawLiving.position(), rawLiving);
                    if (activeProjection == null) throw ProgramProjection.unavailable();
                }
                if (activeProjection != null || origin instanceof ProgramProjection) {
                    target = activeProjection == null ? requireLivingTarget(entityReference) : activeProjection.requireHostileLiving(player);
                    if (activeProjection == null && !canProject) requireEntityInRange(target);
                    if (origin instanceof ProgramProjection prior) {
                        if (prior.level() != target.level()) throw ProgramProjection.unavailable();
                        start = prior.requireEntity(player).getBoundingBox().getCenter();
                    } else if (origin != null && origin != player && origin instanceof Entity source) {
                        if (source.level() != target.level() || !source.isAlive() || source.isRemoved()
                                || !(source.level() instanceof ServerLevel sourceLevel)
                                || ProgramProjection.loaded(sourceLevel, source.blockPosition()) == null
                                || !sourceLevel.mayInteract(player, source.blockPosition())) {
                            throw ProgramProjection.unavailable();
                        }
                        start = source.getBoundingBox().getCenter();
                    } else start = activeProjection != null ? activeProjection.origin() : player.getBoundingBox().getCenter();
                    requireHostileActionAllowed(target);
                    return;
                }
                target = requireLivingTarget(entityReference);
                Entity source;
                if (origin == null || origin == player) {
                    source = player;
                } else if (origin instanceof Entity explicitOrigin) {
                    if (explicitOrigin.level() != target.level() || !explicitOrigin.isAlive() || explicitOrigin.isRemoved()) {
                        throw new IllegalArgumentException("Arc origin is in another dimension or unavailable");
                    }
                    source = explicitOrigin;
                } else {
                    source = player;
                }
                start = source.getBoundingBox().getCenter();
                if (canProject && !actionReach.permitsStep(source.position(), target.position())) {
                    if (source != player && (!(source.level() instanceof ServerLevel sourceLevel)
                            || ProgramProjection.loaded(sourceLevel, source.blockPosition()) == null
                            || !sourceLevel.mayInteract(player, source.blockPosition()))) {
                        throw ProgramProjection.unavailable();
                    }
                    activeProjection = ProgramProjection.target(player, targets.level(), target.position(), target);
                    if (activeProjection == null) throw ProgramProjection.unavailable();
                    requireHostileActionAllowed(target);
                    return;
                }
                requireEntityInRange(source);
                requireEntityInRange(target);
                if (source != player && !actionReach.permitsStep(source.position(), target.position())) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, null);
                }
                requireHostileActionAllowed(target);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                if (activeProjection != null || initialProjection != null || origin instanceof ProgramProjection) validate();
                charge(Skills.ARC_GENERATE.get(), arcCost(power));
                var system = AbilitySystemServer.getSystem(player);
                var damage = ArcGenerate.programDamage(
                        system.getPlayerAbilityPowerMultiplier(player.getUUID()),
                        system.getPlayerDamageMultiplier(player.getUUID()))
                        * arcDamageScale(power);
                var level = activeProjection == null ? targets.level() : activeProjection.level();
                var source = SkillDamageSource.of(player, Skills.ARC_GENERATE.get());
                if (damage > 0.0f && !ProgramDamage.hurt(ProgramDamage.capture(), target, source, damage, 0, activeProjection,
                        () -> target.hurtServer(level, source, damage))) {
                    throw new IllegalStateException("Arc discharge target rejected damage");
                }
                ElectromasterArcEffects.spawnChainArc(
                        level,
                        start,
                        target.getBoundingBox().getCenter()
                );
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.ELECTRO_ARC_SNAP, 8);
                return ProgramActionTransaction.Undo.NONE;
            }
        };
    }

    /**
     * Legacy magnetic entity control. Block targets are no longer turned into
     * {@code FallingBlockEntity} instances here: structure extraction, control, movement and
     * launch live in the {@code action/structure/*} family through
     * {@link MagneticStructureService}, so this node explicitly rejects block targets instead of
     * keeping a second path. The magnetic-entity pull/launch semantics are unchanged and marked
     * as outside the structure migration surface.
     */
    @Override
    public ProgramActionTransaction.ProgramAction magneticMove(
            Object targetReference,
            ProgramWorldPosition destination,
            float power,
            ElectromasterProgramNodeCatalog.EnergyTargetType targetType,
            ElectromasterProgramNodeCatalog.MagneticMode mode,
            boolean forceMagnetize
    ) {
        var initialProjection = targetReference instanceof ProgramProjection handle ? handle : null;
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;
            private String targetKey;
            private Vec3 targetPosition;
            private boolean wasControlled;
            private ControlDestination previousControl;
            private @Nullable ProgramProjection activeProjection;

            @Override
            public void validate() {
                requireCasterReady(Skills.MAGNET_MANIPULATION.get());
                if (targetType != ElectromasterProgramNodeCatalog.EnergyTargetType.ENTITY) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.MAGNETIC_MOVE_LEGACY_BLOCK, "block", null);
                }
                var canProject = org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player);
                activeProjection = initialProjection;
                if (activeProjection == null && canProject && targetReference instanceof Entity raw
                        && raw.isAlive() && !raw.isRemoved() && raw.level() instanceof ServerLevel rawLevel) {
                    var destVec = new Vec3(destination.x(), destination.y(), destination.z());
                    if (rawLevel != targets.level()
                            || !destination.dimension().equals(targets.level().dimension().identifier())
                            || !actionReach.contains(raw.position())
                            || !actionReach.permitsStep(raw.getBoundingBox().getCenter(), destVec)) {
                        activeProjection = ProgramProjection.targetAny(player, rawLevel, raw.position(), raw);
                        if (activeProjection == null) throw ProgramProjection.unavailable();
                    }
                }
                target = activeProjection == null ? requireEntityTarget(targetReference) : activeProjection.requireEntity(player);
                if (activeProjection == null) {
                    targetPosition = targets.requireSameDimensionPosition(destination);
                    requirePositionInRange(targetPosition);
                    requireEntityInRange(target);
                } else {
                    var point = ProgramProjection.requirePoint(player, destination);
                    targetPosition = point.origin();
                    if (point.level() != activeProjection.level() || !activeProjection.permitsMovement(player, target, targetPosition, true))
                        throw ProgramProjection.unavailable();
                }
                targetKey = entityKey(target);
                if (!MagnetManipulation.isMagnetic(target) && !forceMagnetize) {
                    throw new IllegalArgumentException("Entity target is not magnetic");
                }
                requireMovementAllowed(target);
                if (mode == ElectromasterProgramNodeCatalog.MagneticMode.LAUNCH
                        && !target.isAlive()) {
                    throw new IllegalArgumentException("Magnetic launch target is not controlled");
                }
                var origin = target.getBoundingBox().getCenter();
                if (activeProjection == null && !actionReach.permitsStep(origin, targetPosition)) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, "destination", Double.toString(actionReach.playerRadius()));
                }
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                if (activeProjection != null || initialProjection != null) validate();
                return applyMagneticEntity(target, forceMagnetize, magneticMoveCost(power), this::move);
            }

            private ProgramActionTransaction.Undo move() {
                var projection = activeProjection;
                var roster = controlled();
                wasControlled = roster.containsKey(targetKey);
                previousControl = CONTROL_DESTINATIONS.get(player.getUUID());
                if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                    throw new IllegalStateException("Target rejected magnetic movement");
                }
                var previous = new HashMap<Entity, Vec3>();
                if (mode == ElectromasterProgramNodeCatalog.MagneticMode.PULL) {
                    roster.put(targetKey, target);
                    roster.entrySet().removeIf(entry -> !entry.getValue().isAlive()
                            || entry.getValue().level() != target.level()
                            || projection != null && entry.getValue() != target);
                    CONTROL_DESTINATIONS.put(player.getUUID(),
                            new ControlDestination(player, targetPosition, power, projection));
                    moveControlledTargets(player, roster, targetPosition, power, previous);
                } else {
                    previous.put(target, target.getDeltaMovement());
                    var origin = target.getBoundingBox().getCenter();
                    var difference = targetPosition.subtract(origin);
                    if (difference.lengthSqr() < 1.0E-12) {
                        throw new IllegalStateException("Magnetic launch produced no velocity");
                    }
                    // Magnetic-entity launch keeps the legacy path-contact settlement; block
                    // structures settle real contacts through the structure node family instead.
                    damageAlongTrajectory(target, origin, targetPosition, power, projection);
                    if (target instanceof FallingBlockEntity) target.setNoGravity(false);
                    setVelocity(target, difference.normalize().scale(magneticLaunchSpeed(power)));
                    roster.remove(targetKey);
                    if (roster.isEmpty()) {
                        CONTROLLED.remove(player.getUUID(), roster);
                        CONTROL_DESTINATIONS.remove(player.getUUID());
                    }
                }
                return () -> {
                    for (var entry : previous.entrySet()) {
                        if (targets.sameUsableLevel(entry.getKey()) || projection != null
                                && entry.getKey().level() == projection.level() && !entry.getKey().isRemoved()) {
                            setVelocity(entry.getKey(), entry.getValue());
                        }
                    }
                    if (mode == ElectromasterProgramNodeCatalog.MagneticMode.LAUNCH
                            && targets.sameUsableLevel(target)) {
                        target.setNoGravity(target instanceof FallingBlockEntity);
                        controlled().put(targetKey, target);
                    } else if (!wasControlled) {
                        roster.remove(targetKey);
                    }
                    restoreControlDestination(player.getUUID(), previousControl);
                };
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction pushVelocity(
            Object reference, ProgramDirection direction, double speed, boolean forceMagnetize
    ) {
        return () -> {
            requireCasterReady(Skills.MAGNET_MANIPULATION.get());
            var projection = reference instanceof ProgramProjection handle ? handle : null;
            Entity target;
            if (projection != null) {
                target = projection.requireEntity(player);
            } else if (reference instanceof Entity raw && raw.isAlive() && !raw.isRemoved()
                    && (raw.level() != targets.level() || !actionReach.contains(raw.position()))
                    && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                    && raw.level() instanceof ServerLevel rawLevel) {
                projection = ProgramProjection.targetAny(player, rawLevel, raw.position(), raw);
                if (projection == null) throw ProgramProjection.unavailable();
                target = raw;
            } else {
                target = requireEntityTarget(reference);
                requireEntityInRange(target);
            }
            if (!MagnetManipulation.isMagnetic(target) && !forceMagnetize) {
                throw new IllegalArgumentException("Entity target is not magnetic");
            }
            requireMovementAllowed(target);
            if (speed == 0) return ProgramActionTransaction.Undo.NONE;
            if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                throw new IllegalArgumentException("Target rejected magnetic movement");
            }
            var activeProjection = projection;
            return applyMagneticEntity(target, forceMagnetize, magneticMoveCost(1), () ->
                    impulses.add(player, target, new Vec3(direction.x(), direction.y(), direction.z())
                            .scale(Math.clamp(speed / 20, -64, 64)), magneticLaunchSpeed(1), activeProjection));
        };
    }

    private ProgramActionTransaction.Undo applyMagneticEntity(
            Entity target, boolean forceMagnetize, float cost, Supplier<ProgramActionTransaction.Undo> action
    ) {
        var payment = forceMagnetize && !MagnetManipulation.isMagnetic(target) ? debitMagnetization() : null;
        try {
            var undo = StructureProgramActions.execute(player, Skills.MAGNET_MANIPULATION.get(),
                    cost * costMultiplier, action, ignored -> true);
            if (payment != null) {
                MagneticImbuement.apply((ServerLevel) target.level(), target);
                payment.commit();
            }
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.ELECTRO_MAGNET_CHANNEL, 12);
            return undo;
        } finally {
            if (payment != null) payment.rollback();
        }
    }

    private AbilityResourceAccount.Debit debitMagnetization() {
        var payment = AbilitySystemServer.getSystem(player).getIronSandResourceService().account(player)
                .debit(MagneticImbuement.IRON_SAND_COST);
        if (payment == null) throw new ProgramActionFailure(ProgramVmDiagnostic.INSUFFICIENT_IRON_SAND, null);
        return payment;
    }

    @Override
    public ProgramActionTransaction.ProgramAction magneticTransfer(
            ProgramBlockPosition position, int slot, boolean collect, boolean forceMagnetize
    ) {
        return () -> {
            var skill = Skills.MAGNET_MANIPULATION.get();
            requireCasterReady(skill);
            var projection = actionReach.projection(position.center());
            var level = projection == null ? targets.level() : projection.level();
            var pos = projection == null ? requireLocalBlock(position) : projection.requireBlock(player);
            if (projection != null && !ProgramProjection.loadedArea(level, new net.minecraft.world.phys.AABB(pos).inflate(2)))
                throw ProgramProjection.unavailable();
            var plan = MagneticTransfer.plan(level, player, pos, slot, collect);
            if (!plan.magnetic() && !forceMagnetize) throw new IllegalArgumentException("Transfer target is not magnetic");
            var payment = plan.magnetic() ? null : debitMagnetization();
            try {
                var moved = StructureProgramActions.execute(player, skill, magneticMoveCost(1) * costMultiplier,
                        () -> (projection == null || projection.blockAvailable(player, true))
                                && plan.move().getAsBoolean(), Boolean.TRUE::equals);
                if (!moved) throw new IllegalStateException("Magnetic transfer was blocked");
                if (payment != null) payment.commit();
                return ProgramActionTransaction.Undo.NONE;
            } finally {
                if (payment != null) payment.rollback();
            }
        };
    }

    @Override
    public StructureOperation extractStructure(ProgramBlockPosition host, int budget,
                                               boolean forceMagnetize) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        if (pendingExtraction == null && pendingCaptureOperation == null) {
            var seed = requireStructureHost(host);
            if (forceMagnetize) pendingMagnetizationPayment = debitMagnetization();
            MagneticStructureService.ProgramResult result;
            try {
                result = StructureProgramActions.execute(player, Skills.MAGNET_MANIPULATION.get(),
                        STRUCTURE_EXTRACT_COST * costMultiplier,
                        () -> MagneticStructureService.programExtract(player, seed, budget, forceMagnetize),
                        value -> value.status() == MagneticStructureService.ProgramStatus.COMPLETED
                                || value.status() == MagneticStructureService.ProgramStatus.PENDING);
            } catch (RuntimeException failure) {
                clearPendingExtraction(true);
                throw failure;
            }
            if (result.status() != MagneticStructureService.ProgramStatus.COMPLETED
                    && result.status() != MagneticStructureService.ProgramStatus.PENDING) {
                clearPendingExtraction(true);
                return StructureOperation.result(operationResult(result));
            }
            pendingExtraction = MagneticStructureService.programSession(player)
                    .map(state -> state.reference()).orElse(null);
            pendingCaptureOperation = MagneticStructureService.pendingProgramCapture(player).orElse(null);
            captureMonitor.track(Optional.ofNullable(pendingCaptureOperation));
            extractionHost = (ServerLevel) player.level();
            pendingForceMagnetize = forceMagnetize;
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
        var state = MagneticStructureService.programSession(player).orElse(null);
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
        if (state.stage() == MagneticStructureService.Stage.CAPTURING
                || state.stage() == MagneticStructureService.Stage.AWAITING_PHYSICS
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
        if (pendingForceMagnetize) MagneticImbuement.apply(targets.level(), reference);
        MagneticStructureService.handoffCompletedCapture(player, reference);
        return StructureOperation.structure(programReference(reference),
                ProgramStructureOperationResult.completed("committed", reference));
    }

    @Override
    public StructureOperation controlStructure(ProgramStructureReference structure) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        Objects.requireNonNull(structure, "structure");
        if (SubLevelStructureRefs.isSubLevel(structure.reference())) {
            return StructureProgramActions.execute(player, Skills.MAGNET_MANIPULATION.get(),
                    STRUCTURE_CONTROL_COST * costMultiplier,
                    () -> controlSubLevelStructure(structure),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        var result = StructureProgramActions.execute(player, Skills.MAGNET_MANIPULATION.get(),
                STRUCTURE_CONTROL_COST * costMultiplier,
                () -> MagneticStructureService.programControl(
                player, structure.reference(), structure.runtimeId()),
                value -> value.status() == MagneticStructureService.ProgramStatus.COMPLETED);
        if (result.status() != MagneticStructureService.ProgramStatus.COMPLETED) {
            return StructureOperation.result(operationResult(result));
        }
        var session = MagneticStructureService.programSession(player).orElse(null);
        if (session == null || !structure.reference().equals(session.reference())) {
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
        return operationResult(MagneticStructureService.programStopMove(player, control.reference(), control.controlId()));
    }

    @Override
    public @NonNull ProgramStructureOperationResult structureControlStatus(@NonNull ProgramStructureControl control) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        var rejection = validateControl(control);
        return rejection == null ? org.academy.internal.common.ability.program.ProgramStructureControlChecks.inspect(player, control, actionReach)
                : ProgramStructureOperationResult.rejected(rejection);
    }

    @Override
    public StructureOperation moveStructure(ProgramStructureControl control,
                                            @Nullable ProgramWorldPosition target,
                                            @Nullable ProgramStructureAnchor anchor,
                                            double seconds) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        var rejection = validateControl(control);
        if (rejection != null) return StructureOperation.rejected(rejection);
        if (SubLevelStructureRefs.isSubLevel(control.reference())) {
            return StructureProgramActions.execute(player, Skills.MAGNET_MANIPULATION.get(),
                    STRUCTURE_MOVE_COST * costMultiplier,
                    () -> moveSubLevelStructure(control, target, anchor, seconds),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        var destination = resolveMoveTarget(control, target, anchor);
        if (destination == null) return StructureOperation.rejected("move_target_unavailable");
        if (!Double.isFinite(seconds) || seconds < 0.1 || seconds > MAXIMUM_MOVE_SECONDS) {
            return StructureOperation.rejected("invalid_duration");
        }
        var result = StructureProgramActions.execute(player, Skills.MAGNET_MANIPULATION.get(),
                STRUCTURE_MOVE_COST * costMultiplier,
                () -> MagneticStructureService.programMove(player, control.reference(),
                control.controlId(), destination, (long) Math.ceil(seconds * 20.0),
                anchor == null ? null : anchor.localPosition()),
                value -> value.status() == MagneticStructureService.ProgramStatus.COMPLETED);
        return StructureOperation.result(operationResult(result));
    }

    @Override
    public StructureOperation rotateStructure(ProgramStructureControl control,
                                              @Nullable ProgramStructurePose pose) {
        return StructureOperation.result(rotateOrientation(control, pose).result());
    }

    @Override
    public @NonNull Operation rotateOrientation(@NonNull ProgramStructureControl control, @Nullable ProgramStructurePose pose) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        return orientationControls.rotate(control, pose, Skills.MAGNET_MANIPULATION.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation resetOrientation(@NonNull ProgramStructureControl control, @NonNull ResetRequest request) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        return orientationControls.reset(control, request, Skills.MAGNET_MANIPULATION.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation spinStructure(@NonNull ProgramStructureControl control, @NonNull SpinRequest request) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        return orientationControls.spin(control, request, Skills.MAGNET_MANIPULATION.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation orientationStatus(@NonNull ProgramStructureControl control, @NonNull UUID operationId) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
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
        if (pendingMagnetizationPayment != null) {
            if (cancel) pendingMagnetizationPayment.rollback();
            else pendingMagnetizationPayment.commit();
            pendingMagnetizationPayment = null;
        }
        if (cancel) {
            if (pendingCaptureOperation != null) {
                MagneticStructureService.cancelProgramCapture(player, pendingCaptureOperation);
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
                                              float power) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        var rejection = validateControl(control);
        if (rejection != null) return StructureOperation.rejected(rejection);
        if (SubLevelStructureRefs.isSubLevel(control.reference())) {
            return StructureProgramActions.execute(player, Skills.MAGNET_MANIPULATION.get(),
                    STRUCTURE_LAUNCH_COST * costMultiplier,
                    () -> launchSubLevelStructure(control, direction, power),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        var normalized = normalized(direction);
        var speedScale = ProgramPowerScale.interpolate(ProgramPowerScale.require(power), 0.5, 1.0, 1.5);
        var result = StructureProgramActions.execute(player, Skills.MAGNET_MANIPULATION.get(),
                STRUCTURE_LAUNCH_COST * costMultiplier,
                () -> MagneticStructureService.programLaunch(player, control.reference(),
                control.controlId(), normalized, speedScale),
                value -> value.status() == MagneticStructureService.ProgramStatus.COMPLETED);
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
        var result = MagneticStructureService.programRelease(player, control.reference(), control.controlId());
        return StructureOperation.result(operationResult(result));
    }

    @Override
    public StructureOperation staticizeStructure(ProgramStructureReference structure,
                                                 @Nullable ProgramBlockPosition target) {
        requireCasterReady(Skills.MAGNET_MANIPULATION.get());
        Objects.requireNonNull(structure, "structure");
        if (SubLevelStructureRefs.isSubLevel(structure.reference())) {
            return StructureOperation.result(subLevelControls.staticize(structure, target));
        }
        var cells = MagneticStructureService.programSession(player)
                .filter(session -> structure.reference().equals(session.reference()))
                .map(MagneticStructureService.Session::capturedCells)
                .orElse(List.of());
        return StructureOperation.result(StructureStaticizationRunner.staticize(
                player, structure, target, cells));
    }

    @Override
    public List<ProgramBlockPosition> chargeableBlocksAround(
            ProgramWorldPosition center,
            double radius
    ) {
        var area = ProgramReach.query(player, ElectromasterProgramNodeCatalog.ELECTROMASTER).resolve();
        var canProject = org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player);
        if (canProject) {
            var point = ProgramProjection.requirePoint(player, center);
            var level = point.level();
            var origin = point.origin();
            var bounded = Math.clamp(radius, 0.0, Math.max(area.maximumRadius(), 128.0));
            var boundedSq = bounded * bounded;
            var minimum = BlockPos.containing(origin.add(-bounded, -bounded, -bounded));
            var maximum = BlockPos.containing(origin.add(bounded, bounded, bounded));
            int minY = Math.max(minimum.getY(), level.getMinY());
            int maxY = Math.min(maximum.getY(), level.getMaxY() - 1);
            var result = new ArrayList<ProgramBlockPosition>();
            var dimension = level.dimension().identifier();
            var mutable = new BlockPos.MutableBlockPos();
            int inspected = 0;
            final int inspectionBudget = 16_384;
            outer:
            for (int cx = minimum.getX() >> 4; cx <= maximum.getX() >> 4; cx++) {
                for (int cz = minimum.getZ() >> 4; cz <= maximum.getZ() >> 4; cz++) {
                    var chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    var sections = chunk.getSections();
                    int x0 = Math.max(minimum.getX(), cx << 4);
                    int x1 = Math.min(maximum.getX(), (cx << 4) + 15);
                    int z0 = Math.max(minimum.getZ(), cz << 4);
                    int z1 = Math.min(maximum.getZ(), (cz << 4) + 15);
                    for (int baseY = minY & ~15; baseY <= maxY; baseY += 16) {
                        var section = sections[(baseY - level.getMinY()) >> 4];
                        if (section.hasOnlyAir()) continue;
                        int y0 = Math.max(baseY, minY);
                        int y1 = Math.min(baseY + 15, maxY);
                        for (int y = y0; y <= y1; y++) {
                            for (int z = z0; z <= z1; z++) {
                                for (int x = x0; x <= x1; x++) {
                                    if (++inspected > inspectionBudget) break outer;
                                    if (section.getBlockState(x & 15, y & 15, z & 15).isAir()) continue;
                                    if (origin.distanceToSqr(x + 0.5, y + 0.5, z + 0.5) > boundedSq) continue;
                                    mutable.set(x, y, z);
                                    if (!level.getWorldBorder().isWithinBounds(mutable)
                                            || !level.mayInteract(player, mutable)
                                            || !EnergyChargeHelper.hasBlockEnergyStorage(level, mutable)) continue;
                                    result.add(new ProgramBlockPosition(dimension, x, y, z));
                                    if (result.size() >= MAX_QUERY_RESULTS) break outer;
                                }
                            }
                        }
                    }
                }
            }
            return List.copyOf(result);
        }
        var level = targets.level();
        var origin = targets.requireLocalPosition(center);
        var bounded = Math.clamp(radius, 0.0, area.maximumRadius());
        var minimum = BlockPos.containing(origin.add(-bounded, -bounded, -bounded));
        var maximum = BlockPos.containing(origin.add(bounded, bounded, bounded));
        var result = new ArrayList<ProgramBlockPosition>();
        var dimension = level.dimension().identifier();
        for (var pos : BlockPos.betweenClosed(minimum, maximum)) {
            if (result.size() >= MAX_QUERY_RESULTS) break;
            if (Vec3.atCenterOf(pos).distanceToSqr(origin) > bounded * bounded
                    || !area.contains(Vec3.atCenterOf(pos))
                    || !level.hasChunkAt(pos)
                    || !level.mayInteract(player, pos)
                    || !EnergyChargeHelper.hasBlockEnergyStorage(level, pos)) continue;
            result.add(new ProgramBlockPosition(dimension, pos.getX(), pos.getY(), pos.getZ()));
        }
        return List.copyOf(result);
    }

    @Override
    public List<?> magneticEntitiesAround(ProgramWorldPosition center, double radius) {
        var limit = org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                ? Double.MAX_VALUE
                : ProgramReach.query(player, ElectromasterProgramNodeCatalog.ELECTROMASTER).resolve().maximumRadius();
        return targets.entitiesAround(center, Math.clamp(radius, 0.0, limit)).stream()
                .filter(Entity.class::isInstance)
                .map(Entity.class::cast)
                .filter(MagnetManipulation::isMagnetic)
                .limit(MAX_QUERY_RESULTS)
                .toList();
    }

    @Override
    public OptionalDouble entityEnergyFraction(Object entityReference) {
        Entity entity;
        if (entityReference instanceof ProgramProjection handle) {
            entity = handle.requireEntity(player);
        } else if (entityReference instanceof Entity raw && raw.isAlive() && !raw.isRemoved()
                && raw.level() instanceof ServerLevel rawLevel
                && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                && ProgramProjection.targetAny(player, rawLevel, raw.position(), raw) != null) {
            entity = raw;
        } else {
            entity = requireEntityTarget(entityReference);
        }
        return entity instanceof LivingEntity living
                ? EnergyChargeHelper.entityEnergyFraction(living)
                : OptionalDouble.empty();
    }

    @Override
    public OptionalDouble blockEnergyFraction(ProgramBlockPosition block) {
        var projection = actionReach.projection(block.center());
        if (projection != null) {
            return EnergyChargeHelper.blockEnergyFraction(projection.level(), projection.requireBlock(player));
        }
        return EnergyChargeHelper.blockEnergyFraction(targets.level(), requireLocalBlock(block));
    }

    @Override
    public int redstonePower(ProgramBlockPosition block) {
        var projection = actionReach.projection(block.center());
        if (projection != null) {
            var pos = projection.requireBlock(player);
            if (!ProgramProjection.loadedArea(projection.level(), new net.minecraft.world.phys.AABB(pos).inflate(2))) {
                throw ProgramProjection.unavailable();
            }
            return projection.level().getBestNeighborSignal(pos);
        }
        return targets.level().getBestNeighborSignal(requireLocalBlock(block));
    }

    @Override
    public ProgramActionTransaction.ProgramAction rechargeBlocks(List<ProgramBlockPosition> blocks,
                                                                  boolean redstone, int parameter) {
        if (org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)) {
            boolean anyRemote = blocks.stream().anyMatch(block -> !block.dimension().equals(targets.level().dimension().identifier())
                    || !actionReach.contains(new Vec3(block.x() + 0.5, block.y() + 0.5, block.z() + 0.5)));
            if (anyRemote) {
                var handles = blocks.stream()
                        .map(block -> ProgramProjection.requirePoint(player, block.center()))
                        .toList();
                return rechargeProjectedBlocks(handles, redstone, parameter);
            }
        }
        return recharge(blocks.size(), List.of(), () -> blocks.stream().map(this::requireLocalBlock)
                .distinct().toList(), redstone, parameter);
    }

    @Override
    public ProgramActionTransaction.ProgramAction rechargeProjectedBlocks(List<ProgramProjection> blocks,
                                                                         boolean redstone, int parameter) {
        if (blocks.isEmpty()) throw ProgramProjection.unavailable();
        var handles = List.copyOf(blocks);
        return recharge(handles.size(), handles, () -> handles.stream().map(handle -> {
            if (handle.level() != handles.getFirst().level()) throw ProgramProjection.unavailable();
            return handle.requireBlock(player);
        }).distinct().toList(), redstone, parameter);
    }

    private ProgramActionTransaction.ProgramAction recharge(int count, List<ProgramProjection> handles,
            Supplier<List<BlockPos>> resolve, boolean redstone, int parameter) {
        var skill = Skills.CURRENT_RECHARGE.get();
        return () -> {
            requireCasterReady(skill);
            if (count < 1 || count > 64 || parameter < 1 || redstone && parameter > 1200) {
                throw new IllegalArgumentException("Invalid batch recharge");
            }
            var level = handles.isEmpty() ? targets.level() : handles.getFirst().level();
            var positions = resolve.get();
            for (var pos : positions) {
                if (!handles.isEmpty() && redstone && !CurrentRecharge.Server.signalAreaLoaded(level, pos)) {
                    throw ProgramProjection.unavailable();
                }
                if (level.getBlockState(pos).isAir() || !redstone && !EnergyChargeHelper.hasBlockEnergyStorage(level, pos)) {
                    throw new IllegalArgumentException("Block cannot be charged");
                }
            }
            charge(skill, 15.0f * positions.size());
            if (redstone) {
                var lease = handles.isEmpty() ? CurrentRecharge.Server.startRedstoneCharge(player, positions, parameter)
                        : CurrentRecharge.Server.startProjectedSignal(player, handles, parameter);
                return lease::unregister;
            }
            for (var pos : positions) EnergyChargeHelper.chargeBlock(level, pos, null, parameter);
            return ProgramActionTransaction.Undo.NONE;
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction currentRecharge(
            Object targetReference,
            ElectromasterProgramNodeCatalog.EnergyTargetType targetType
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private LivingEntity entity;
            private BlockPos block;
            private @Nullable ProgramProjection projection;

            @Override
            public void validate() {
                requireCasterReady(Skills.CURRENT_RECHARGE.get());
                if (targetType == ElectromasterProgramNodeCatalog.EnergyTargetType.ENTITY) {
                    projection = targetReference instanceof ProgramProjection handle ? handle : null;
                    Entity resolved;
                    if (projection != null) {
                        resolved = projection.requireLiving(player);
                    } else if (targetReference instanceof LivingEntity rawLiving && rawLiving.isAlive() && !rawLiving.isRemoved()
                            && (rawLiving.level() != targets.level() || !actionReach.contains(rawLiving.position()))
                            && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                            && rawLiving.level() instanceof ServerLevel rawLevel) {
                        projection = ProgramProjection.targetAny(player, rawLevel, rawLiving.position(), rawLiving);
                        if (projection == null) throw ProgramProjection.unavailable();
                        resolved = rawLiving;
                    } else {
                        resolved = requireEntityTarget(targetReference);
                    }
                    if (!(resolved instanceof LivingEntity living)) {
                        throw new IllegalArgumentException("Current Recharge needs a living entity");
                    }
                    entity = living;
                    if (projection == null) requireEntityInRange(entity);
                    if (!EnergyChargeHelper.hasEntityEnergyStorage(entity)) {
                        throw new ProgramActionFailure(ProgramVmDiagnostic.RECHARGE_ENTITY_NO_STORAGE,
                                "entity", null);
                    }
                } else {
                    projection = actionReach.projection(((ProgramBlockPosition) targetReference).center());
                    block = projection == null ? requireLocalBlock(targetReference) : projection.requireBlock(player);
                    if (projection != null && !CurrentRecharge.Server.signalAreaLoaded(projection.level(), block))
                        throw ProgramProjection.unavailable();
                }
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                validate();
                charge(Skills.CURRENT_RECHARGE.get(), 15.0f);
                var context = CurrentRecharge.Server.startProgramCharge(player, entity, block, projection);
                return context::unregister;
            }
        };
    }

    private StructureOperation controlSubLevelStructure(ProgramStructureReference structure) {
        if (!subLevelControls.hasMagneticParticipation(structure)) return StructureOperation.rejected("no_magnetic_participation");
        var acquisition = subLevelControls.acquire(structure);
        if (acquisition.control() == null) return StructureOperation.result(acquisition.result());
        issuedControls.put(acquisition.control().controlId(), acquisition.control());
        return StructureOperation.control(acquisition.control(), acquisition.result());
    }

    private StructureOperation moveSubLevelStructure(ProgramStructureControl control,
                                                      @Nullable ProgramWorldPosition target,
                                                      @Nullable ProgramStructureAnchor anchor,
                                                      double seconds) {
        return StructureOperation.result(subLevelControls.moveMagnetic(control, target, anchor, seconds));
    }

    private StructureOperation launchSubLevelStructure(ProgramStructureControl control,
                                                       ProgramDirection direction, float power) {
        if (!subLevelControls.hasMagneticParticipation(new ProgramStructureReference(
                control.reference(), control.structureRuntimeId()))) {
            return StructureOperation.rejected("no_magnetic_participation");
        }
        var speedScale = ProgramPowerScale.interpolate(ProgramPowerScale.require(power), 0.5, 1.0, 1.5);
        return StructureOperation.result(subLevelControls.launch(control, normalized(direction),
                MagneticStructureService.launchSpeed(speedScale)));
    }

    @Override
    public @NonNull Optional<ProgramWorldPosition> positionOf(@NonNull Object entityReference) {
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

    private void requireCasterReady(Skill skill) {
        if (!player.isAlive()
                || player.hasDisconnected()
                || player.isSpectator()
                || !skill.isEnabled(player)) {
            throw new IllegalStateException("Required Electromaster skill is unavailable");
        }
    }

    private Entity requireEntityTarget(Object value) {
        if (!(value instanceof Entity entity) || !targets.sameUsableLevel(entity)) {
            throw new IllegalArgumentException("Entity target is invalid");
        }
        return entity;
    }

    private LivingEntity requireLivingTarget(Object value) {
        var entity = requireEntityTarget(value);
        if (!(entity instanceof LivingEntity living) || living == player) {
            throw new IllegalArgumentException("Arc discharge needs another living entity");
        }
        return living;
    }

    private BlockPos requireLocalBlock(Object value) {
        if (!(value instanceof ProgramBlockPosition(var dimension, var x, var y, var z))
                || !dimension.equals(targets.level().dimension().identifier())) {
            throw new IllegalArgumentException("Block target is in another dimension");
        }
        var position = new BlockPos(x, y, z);
        if (!targets.level().hasChunkAt(position)
                || position.getY() < targets.level().getMinY()
                || position.getY() >= targets.level().getMaxY()
                || !actionReach.contains(Vec3.atCenterOf(position))) {
            throw new IllegalArgumentException("Block target is outside program range");
        }
        return position;
    }

    private BlockPos requireStructureHost(ProgramBlockPosition block) {
        if (block == null) {
            throw new IllegalArgumentException("Structure host block is missing");
        }
        var center = targets.requireSameDimensionPosition(new ProgramWorldPosition(
                block.dimension(), block.x() + 0.5, block.y() + 0.5, block.z() + 0.5));
        if (!actionReach.permitsPoint(targets.level(), center)) {
            throw new IllegalArgumentException("Structure host block is outside program range");
        }
        var position = new BlockPos(block.x(), block.y(), block.z());
        if (!targets.level().hasChunkAt(position) || !targets.level().isInWorldBounds(position)) {
            throw new IllegalArgumentException("Structure host block is unavailable");
        }
        return position;
    }

    private ProgramStructureReference programReference(StructureRef reference) {
        var handle = StructureSpaces.resolve(targets.level().getServer(), reference).orElseThrow(() ->
                new IllegalStateException("Committed structure handle is unavailable"));
        return new ProgramStructureReference(reference, handle.runtimeId());
    }

    private static ProgramStructureOperationResult operationResult(
            MagneticStructureService.ProgramResult result) {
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

    private @Nullable Vec3 resolveMoveTarget(ProgramStructureControl control,
                                             @Nullable ProgramWorldPosition target,
                                             @Nullable ProgramStructureAnchor anchor) {
        Vec3 point = null;
        Vec3 anchorWorld = null;
        if (anchor != null) {
            if (!anchor.structure().reference().equals(control.reference())
                    || !anchor.structure().runtimeId().equals(control.structureRuntimeId())) {
                return null;
            }
            var state = StructureDynamics.motion(targets.level(), control.reference()).orElse(null);
            if (state == null) return null;
            anchorWorld = state.pose().localToWorldPoint(Vec3.atCenterOf(anchor.localPosition()));
            point = anchorWorld;
        }
        if (target != null) {
            point = targets.requireSameDimensionPosition(target);
        }
        if (point == null) return null;
        if (anchorWorld != null && target != null) {
            var state = StructureDynamics.motion(targets.level(), control.reference()).orElse(null);
            if (state == null) return null;
            var center = state.pose().localToWorldPoint(state.localCenterOfMass());
            point = point.add(center.subtract(anchorWorld));
        }
        if (!actionReach.permitsPoint(targets.level(), point)) return null;
        return point;
    }

    private Map<String, Entity> controlled() {
        return CONTROLLED.computeIfAbsent(player.getUUID(), _ -> new HashMap<>());
    }

    private static String entityKey(Entity entity) {
        return "entity:" + entity.getUUID();
    }

    private void damageAlongTrajectory(
            Entity launched,
            Vec3 origin,
            Vec3 destination,
            float power, @Nullable ProgramProjection projection
    ) {
        var system = AbilitySystemServer.getSystem(player);
        var damage = 8.0f
                * system.getPlayerAbilityPowerMultiplier(player.getUUID())
                * system.getPlayerDamageMultiplier(player.getUUID())
                * ProgramPowerScale.damageMultiplier(power);
        if (damage <= 0.0f) return;
        var trajectory = destination.subtract(origin);
        var trajectoryLength = trajectory.length();
        var direction = trajectoryLength > 1.0E-12
                ? trajectory.scale(1.0 / trajectoryLength)
                : new Vec3(0.0, 1.0, 0.0);
        var source = SkillDamageSource.of(player, Skills.MAGNET_MANIPULATION.get());
        var level = projection == null ? targets.level() : projection.level();
        var visited = new java.util.HashSet<UUID>();
        int steps = Math.max(1, (int) Math.ceil(trajectoryLength / 32.0));
        double stepLength = trajectoryLength / steps;
        for (int step = 0; step < steps; step++) {
            var segStart = origin.add(direction.scale(step * stepLength));
            var segEnd = origin.add(direction.scale((step + 1) * stepLength));
            if (!ProgramProjection.loadedArea(level, new net.minecraft.world.phys.AABB(segStart, segEnd).inflate(1.5))) {
                break;
            }
            for (var living : ViewTargetScanner.scan(
                    level,
                    LivingEntity.class,
                    segStart,
                    direction,
                    stepLength,
                    ViewTargetScanner.centeredCylinder(1.0),
                    value -> value != player
                            && value != launched
                            && value.isAlive()
                            && !CtaFriendlyFireWhitelist.shouldProtect(player, value)
                            && visited.add(value.getUUID())
            )) {
                var handle = projection == null ? null : ProgramProjection.target(player, level, origin, living);
                if (projection != null && handle == null) continue;
                ProgramDamage.hurt(ProgramDamage.capture(), living, source, damage, 0, handle,
                        () -> living.hurtServer(level, source, damage));
            }
        }
    }

    public static void releaseControlled(ServerPlayer player) {
        var controlled = CONTROLLED.remove(player.getUUID());
        CONTROL_DESTINATIONS.remove(player.getUUID());
        if (controlled != null) {
            for (var entity : controlled.values()) {
                if (entity instanceof FallingBlockEntity && entity.isAlive()) entity.setNoGravity(false);
            }
        }
        // Program structure sessions release their own field and magnetization overlay while
        // retaining the captured structure, its region and its inertia.
        MagneticStructureService.releasePrograms(player);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Pre event) {
        for (var entry : List.copyOf(CONTROL_DESTINATIONS.entrySet())) {
            var playerId = entry.getKey();
            var control = entry.getValue();
            var controller = control.controller();
            var roster = CONTROLLED.get(playerId);
            if (roster == null || roster.isEmpty()
                    || controller.hasDisconnected()
                    || !controller.isAlive()
                    || !Skills.MAGNET_MANIPULATION.get().isEnabled(controller)) {
                releaseControlled(controller);
                continue;
            }
            roster.entrySet().removeIf(targetEntry -> {
                var target = targetEntry.getValue();
                var invalid = !target.isAlive()
                        || (control.projection() == null ? target.level() != controller.level()
                        : !control.projection().permitsMovement(controller, target, control.destination(), true))
                        || !MagnetManipulation.isMagnetic(target)
                        || !EntityMotionGuard.canApplyMotionFrom(controller, target);
                if (invalid && target instanceof FallingBlockEntity && target.isAlive()) {
                    target.setNoGravity(false);
                }
                return invalid;
            });
            if (roster.isEmpty()) {
                releaseControlled(controller);
                continue;
            }
            moveControlledTargets(
                    controller, roster, control.destination(), control.power(), null);
        }
        MagneticStructureService.tickPrograms(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        MagneticStructureService.clearProgramsAll();
    }

    private void requireHostileActionAllowed(LivingEntity target) {
        if (CtaFriendlyFireWhitelist.shouldProtect(player, target)
                || org.academy.internal.common.world.damagesource.PvpSetting.shouldPrevent(player, target)) {
            throw new IllegalArgumentException("Friendly-fire policy protects the target");
        }
    }

    private void requireMovementAllowed(Entity target) {
        if (target != player
                && target instanceof LivingEntity living
                && CtaFriendlyFireWhitelist.shouldProtect(player, living)) {
            throw new IllegalArgumentException("Friendly-fire policy protects the target");
        }
    }

    private void requireEntityInRange(Entity entity) {
        if (!actionReach.contains(entity.position())) {
            throw new IllegalArgumentException("Entity target is outside program range");
        }
    }

    private void requirePositionInRange(Vec3 position) {
        if (!actionReach.contains(position)) {
            throw new IllegalArgumentException("Position is outside program range");
        }
    }

    private void charge(Skill skill, float cost) {
        if (!AbilitySystemServer.getSystem(player).tryTimedOccupation(
                player, cost * costMultiplier, skill)) {
            throw new IllegalStateException("Insufficient CP for Electromaster program action");
        }
    }

    private static float requireCostMultiplier(float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier <= 0.0f) {
            throw new IllegalArgumentException("Program cost multiplier must be positive");
        }
        return multiplier;
    }

    private void setVelocity(Entity entity, Vec3 velocity) {
        setVelocity(player, entity, velocity);
    }

    private static void setVelocity(ServerPlayer controller, Entity entity, Vec3 velocity) {
        EntityMotionGuard.runWithMotionSource(controller, () -> entity.setDeltaMovement(velocity));
        entity.hurtMarked = true;
        entity.resetFallDistance();
        if (entity instanceof ServerPlayer targetPlayer) {
            targetPlayer.connection.send(new ClientboundSetEntityMotionPacket(targetPlayer));
        }
    }

    private static void moveControlledTargets(
            ServerPlayer controller,
            Map<String, Entity> roster,
            Vec3 destination,
            float power,
            @Nullable Map<Entity, Vec3> previous
    ) {
        for (var controlledTarget : roster.values()) {
            if (previous != null) {
                previous.put(controlledTarget, controlledTarget.getDeltaMovement());
            }
            var origin = controlledTarget.getBoundingBox().getCenter();
            var difference = destination.subtract(origin);
            var velocity = org.academy.api.common.ability.electromaster.MagneticMovement.calculatePullVelocity(
                    controlledTarget.getDeltaMovement(), origin, destination,
                    difference, magneticMoveSpeed(power), 0.65);
            if (finiteNonZero(velocity)) {
                setVelocity(controller, controlledTarget, velocity);
            }
        }
    }

    private static void restoreControlDestination(
            UUID playerId,
            ControlDestination previous
    ) {
        if (previous == null) CONTROL_DESTINATIONS.remove(playerId);
        else CONTROL_DESTINATIONS.put(playerId, previous);
    }


    private static float arcDamageScale(float power) {
        return ProgramPowerScale.damageMultiplier(power);
    }

    private static float arcCost(float power) {
        return ProgramPowerScale.cost(10.0f, power);
    }

    private static double magneticMoveRange(float power) {
        ProgramPowerScale.require(power);
        return MAX_ACTION_RANGE;
    }

    private static double magneticMoveSpeed(float power) {
        return ProgramPowerScale.interpolate(power, 0.45, 0.8, 1.15);
    }

    private static double magneticLaunchSpeed(float power) {
        return ProgramPowerScale.interpolate(power, 0.8, 1.4, 2.1);
    }

    private static float magneticMoveCost(float power) {
        return ProgramPowerScale.cost(16.0f, power);
    }

    private static Vec3 normalized(ProgramDirection direction) {
        Objects.requireNonNull(direction, "direction");
        var value = new Vec3(direction.x(), direction.y(), direction.z());
        if (!finiteNonZero(value)) {
            throw new IllegalArgumentException("Direction is invalid");
        }
        return value.normalize();
    }

    private static boolean finiteNonZero(Vec3 value) {
        return value != null
                && Double.isFinite(value.x)
                && Double.isFinite(value.y)
                && Double.isFinite(value.z)
                && value.lengthSqr() > 1.0E-12;
    }

    private record ControlDestination(
            ServerPlayer controller,
            Vec3 destination,
            float power, @Nullable ProgramProjection projection
    ) {
    }
}
