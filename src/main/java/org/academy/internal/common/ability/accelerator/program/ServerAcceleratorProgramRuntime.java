package org.academy.internal.common.ability.accelerator.program;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.WhiteWingAction;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramStructureControl;
import org.academy.api.common.ability.program.ProgramStructureOperationResult;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.upgrade.StructureCaptureExtractions;
import org.academy.internal.common.ability.program.ProgramStructureExtraction;
import org.academy.api.common.structure.StructureSpaces;
import org.academy.api.common.structure.StructureTransactions;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.movement.VectorStructureService;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileStateAdapter;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWingActionsRuntime;
import org.academy.api.server.ability.AbilityCastResult;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramActionFailure;
import org.academy.internal.common.ability.program.ProgramStructureCaptureMonitor;
import org.academy.internal.common.ability.program.StructureProgramActions;
import org.academy.internal.common.ability.program.SubLevelProgramControl;
import org.academy.internal.common.ability.program.ProgramOrientationControl;
import org.academy.internal.common.ability.program.StructureStaticizationRunner;
import org.academy.internal.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.jspecify.annotations.Nullable;

import java.util.*;

public final class ServerAcceleratorProgramRuntime implements AcceleratorProgramRuntime, ForwardingProgramTargetResolver {
    private final org.academy.internal.common.ability.program.ProgramImpulseAccumulator impulses =
            new org.academy.internal.common.ability.program.ProgramImpulseAccumulator();
    private final org.academy.internal.common.ability.program.ProgramImpulseAccumulator structureImpulses =
            new org.academy.internal.common.ability.program.ProgramImpulseAccumulator();
    public static final double MAX_QUERY_RANGE = AbilityProgramSpatialRanges.forCategory(
            AcceleratorProgramNodeCatalog.ACCELERATOR).queryRange();
    public static final double MAX_ACTION_RANGE = AbilityProgramSpatialRanges.forCategory(
            AcceleratorProgramNodeCatalog.ACCELERATOR).actionRange();
    public static final int MAX_QUERY_RESULTS = 128;
    private static final float STRUCTURE_EXTRACT_COST = 30.0f;
    private static final float STRUCTURE_CONTROL_COST = 10.0f;
    private static final float STRUCTURE_MOVE_COST = 5.0f;
    private static final float STRUCTURE_LAUNCH_COST = 15.0f;
    private static final double MAXIMUM_MOVE_SECONDS = 10.0;

    private final ServerPlayer player;
    private final float costMultiplier;
    private final ImpactBatch impactBatch = new ImpactBatch();
    private final ServerProgramTargetResolver targets;
    private final UUID runtimeToken = UUID.randomUUID();
    private final SubLevelProgramControl subLevelControls;
    private final ProgramOrientationControl orientationControls;
    private final org.academy.internal.common.ability.program.ServerStructureGroupControl groupControls;
    private @Nullable StructureRef pendingExtraction;
    private @Nullable UUID pendingExtractionTransaction;
    private @Nullable ServerLevel pendingExtractionHost;
    private StructureCaptureExtractions.@Nullable Handle pendingExtractionHandle;
    private final ProgramStructureCaptureMonitor captureMonitor = new ProgramStructureCaptureMonitor();
    private int pendingExtractionTier;
    private long extractionDeadline;
    private final Map<UUID, ProgramStructureControl> issuedControls = new HashMap<>();

    @Override
    public ProgramTargetResolver targetResolver() {
        return targets;
    }

    public ServerAcceleratorProgramRuntime(ServerPlayer player) {
        this(player, 1.0f);
    }

    public ServerAcceleratorProgramRuntime(ServerPlayer player, float costMultiplier) {
        this.player = Objects.requireNonNull(player, "player");
        this.costMultiplier = requireCostMultiplier(costMultiplier);
        targets = new ServerProgramTargetResolver(player, MAX_QUERY_RANGE, MAX_QUERY_RESULTS);
        subLevelControls = new SubLevelProgramControl(player, runtimeToken, MAX_ACTION_RANGE);
        orientationControls = new ProgramOrientationControl(player, MAX_ACTION_RANGE, this::validateOrientationControl);
        groupControls = new org.academy.internal.common.ability.program.ServerStructureGroupControl(player, MAX_ACTION_RANGE, Skills.KINETIC_THROW.get(),
                (STRUCTURE_CONTROL_COST + STRUCTURE_MOVE_COST) * costMultiplier,
                () -> requireCasterReady(Skills.KINETIC_THROW.get()), reference -> null, reference -> org.academy.internal.common.ability.program.ServerStructureGroupMovement.Profile.kinetic(subLevelControls.kineticTier(reference.reference())));
    }

    @Override
    public Object caster() {
        return player;
    }

    @Override
    public ProgramActionTransaction.ProgramAction separateEntity(Object entityReference) {
        return new ProgramActionTransaction.ProgramAction() {
            private LivingEntity target;

            @Override
            public void validate() {
                requireCasterReady(Skills.CROSSING_THE_ABYSS.get());
                if (!(entityReference instanceof LivingEntity living)
                        || !CrossingTheAbyss.Server.canSeparate(player, living)) {
                    throw new IllegalArgumentException("Soul separation target is unavailable");
                }
                target = living;
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                var handle = CrossingTheAbyss.Server.trySeparate(player, target, costMultiplier);
                if (handle == null) throw new IllegalStateException("Soul separation was rejected");
                return handle::cancel;
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction wingSweep() {
        return wingSweep(ProgramPowerScale.DEFAULT);
    }

    @Override
    public ProgramActionTransaction.ProgramAction wingSweep(float power) {
        return whiteWingAction(WhiteWingAction.SWEEP, power);
    }

    @Override
    public ProgramActionTransaction.ProgramAction wingDash() {
        return wingDash(ProgramPowerScale.DEFAULT);
    }

    @Override
    public ProgramActionTransaction.ProgramAction wingDash(float power) {
        return whiteWingAction(WhiteWingAction.DASH, power);
    }

    @Override
    public ProgramActionTransaction.ProgramAction guardEntities(ProgramFactor.Collection targets) {
        return new ProgramActionTransaction.ProgramAction() {
            private List<LivingEntity> subjects = List.of();

            @Override
            public void validate() {
                requireCasterLearned(Skills.WHITE_WING.get());
                subjects = targets.values().stream()
                        .filter(ProgramFactor.Entity.class::isInstance).map(ProgramFactor.Entity.class::cast)
                        .map(reference -> player.level().getEntity(reference.id()))
                        .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).toList();
                var result = WhiteWingActionsRuntime.checkGuard(player, subjects, costMultiplier);
                if (result != AbilityCastResult.ACCEPTED) {
                    throw new IllegalStateException("White-wing guard rejected: " + result);
                }
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                var handle = WhiteWingActionsRuntime.tryGuard(player, subjects, costMultiplier);
                if (handle == null) throw new IllegalStateException("White-wing guard was rejected");
                return handle::stop;
            }
        };
    }

    private ProgramActionTransaction.ProgramAction whiteWingAction(WhiteWingAction action, float power) {
        var costScale = ProgramPowerScale.costMultiplier(power) * costMultiplier;
        var damageScale = ProgramPowerScale.damageMultiplier(power);
        return new ProgramActionTransaction.ProgramAction() {
            @Override
            public void validate() {
                requireCasterReady(Skills.WHITE_WING.get());
                var result = WhiteWingActionsRuntime.check(
                        WhiteWingActionsRuntime.context(player), action, null, costScale);
                if (result != AbilityCastResult.ACCEPTED) {
                    throw new IllegalStateException("White-wing action rejected: " + result);
                }
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                var handle = WhiteWingActionsRuntime.tryAction(player, action, null, costScale, damageScale);
                if (handle == null) throw new IllegalStateException("White-wing action was rejected");
                return handle::stop;
            }
        };
    }

    @Override
    public Optional<Object> lookTarget() {
        var origin = worldPosition(player.getEyePosition());
        var look = player.getViewVector(1.0f);
        if (!isFiniteNonZero(look)) return Optional.empty();
        return raycastEntity(
                origin,
                new ProgramDirection(look.x, look.y, look.z),
                MAX_QUERY_RANGE
        );
    }

    @Override
    public Optional<ProgramBlockPosition> lookBlockTarget() {
        var origin = worldPosition(player.getEyePosition());
        var look = player.getViewVector(1.0f);
        if (!isFiniteNonZero(look)) return Optional.empty();
        return raycastBlock(
                origin,
                new ProgramDirection(look.x, look.y, look.z),
                MAX_QUERY_RANGE
        );
    }

    @Override
    public List<?> incomingProjectiles() {
        return incomingProjectiles(player, MAX_QUERY_RANGE);
    }

    public static List<Projectile> incomingProjectiles(ServerPlayer player, double radius) {
        var center = player.getBoundingBox().getCenter();
        return player.level().getEntitiesOfClass(
                        Projectile.class,
                        player.getBoundingBox().inflate(radius),
                        projectile -> projectile.isAlive()
                                && !projectile.isRemoved()
                                && projectile.getOwner() != player
                                && ServerProgramTargetResolver.isWithinRadius(player.position(), projectile.position(), radius)
                                && isFiniteNonZero(projectile.getDeltaMovement())
                                && projectile.getDeltaMovement().dot(
                                center.subtract(projectile.getBoundingBox().getCenter())) > 0.0
                ).stream()
                .sorted(Comparator.comparing(projectile -> projectile.getUUID().toString()))
                .limit(MAX_QUERY_RESULTS)
                .toList();
    }

    @Override
    public ProgramActionTransaction.ProgramAction applyVector(
            Object entityReference,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    ) {
        var impulse = vector(direction).scale(vectorImpulse(strength));
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;

            @Override
            public void validate() {
                requireCasterReady(Skills.VECTOR_ACCEL.get());
                target = requireMovableEntity(entityReference);
                requireEntityInRange(target, MAX_ACTION_RANGE);
                requireFriendlyMovement(target);
                if (!isFiniteNonZero(impulse)) {
                    throw new IllegalArgumentException("Vector impulse is invalid");
                }
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                    throw new IllegalStateException("Target rejected forced movement");
                }
                charge(Skills.VECTOR_ACCEL.get(), vectorCost(strength));
                var previous = target.getDeltaMovement();
                setVelocity(target, previous.add(impulse));
                return () -> {
                    if (sameUsableLevel(target)) setVelocity(target, previous);
                };
            }
        };
    }

    public ProgramActionTransaction.ProgramAction pushVelocity(Object reference, ProgramDirection direction, double speed) {
        return () -> {
            requireCasterReady(Skills.VECTOR_ACCEL.get());
            var target = requireMovableEntity(reference);
            requireEntityInRange(target, MAX_ACTION_RANGE);
            requireFriendlyMovement(target);
            if (speed == 0) return ProgramActionTransaction.Undo.NONE;
            if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                throw new IllegalArgumentException("Target rejected vector movement");
            }
            charge(Skills.VECTOR_ACCEL.get(), vectorCost(AcceleratorProgramStrength.STANDARD));
            return impulses.add(player, target, vector(direction).scale(Math.clamp(speed / 20, -64, 64)),
                    vectorImpulse(AcceleratorProgramStrength.MAXIMUM));
        };
    }

    public ProgramActionTransaction.ProgramAction pushStructure(
            ProgramStructureReference target, ProgramDirection direction, double speed) {
        return () -> {
            requireCasterReady(Skills.VECTOR_ACCEL.get());
            var body = VectorStructureService.pushBody(player, target.reference(), target.runtimeId(), MAX_ACTION_RANGE)
                    .orElseThrow(() -> new IllegalArgumentException("Structure is unavailable, controlled or outside program range"));
            if (speed == 0) return ProgramActionTransaction.Undo.NONE;
            charge(Skills.VECTOR_ACCEL.get(), vectorCost(AcceleratorProgramStrength.STANDARD));
            return structureImpulses.addStructure(level().getGameTime(), target.runtimeId(), body.velocity(),
                    vector(direction).scale(Math.clamp(speed, -1280, 1280)),
                    vectorImpulse(AcceleratorProgramStrength.MAXIMUM) * 20, body.changeVelocity());
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction rewriteMotion(
            Object entityReference,
            ProgramVector motion,
            float power
    ) {
        var requested = new Vec3(motion.x(), motion.y(), motion.z());
        var maximumSpeed = ProgramPowerScale.interpolate(power, 0.4, 1.2, 2.4);
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;
            private Vec3 boundedMotion;

            @Override
            public void validate() {
                requireCasterReady(Skills.VECTOR_ACCEL.get());
                target = requireMovableEntity(entityReference);
                requireEntityInRange(target, MAX_ACTION_RANGE);
                requireFriendlyMovement(target);
                if (!Double.isFinite(requested.x)
                        || !Double.isFinite(requested.y)
                        || !Double.isFinite(requested.z)) {
                    throw new IllegalArgumentException("Requested motion is invalid");
                }
                boundedMotion = requested.lengthSqr() > maximumSpeed * maximumSpeed
                        ? requested.normalize().scale(maximumSpeed)
                        : requested;
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                validate();
                if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                    throw new IllegalStateException("Target rejected forced movement");
                }
                var previous = target.getDeltaMovement();
                var delta = boundedMotion.subtract(previous).length();
                charge(Skills.VECTOR_ACCEL.get(), ProgramPowerScale.cost(
                        8.0f + (float) delta * 4.0f, power));
                setVelocity(target, boundedMotion);
                return () -> {
                    if (sameUsableLevel(target)) setVelocity(target, previous);
                };
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction kineticImpact(
            Object entityReference,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    ) {
        return impactAction(() -> requireMovableEntity(entityReference)
                .getBoundingBox().getCenter(), direction, impactLevel(strength), null);
    }

    @Override
    public ProgramActionTransaction.ProgramAction kineticShockwave(
            ProgramWorldPosition position,
            ProgramDirection direction,
            float power,
            boolean destroyBlocks,
            int radius
    ) {
        return impactAction(
                () -> requireLocalPosition(position),
                direction,
                KineticEnergyApplied.PROGRAM_IMPACT_LEVEL,
                new ConfiguredShockwave(power, destroyBlocks, radius)
        );
    }

    @Override
    public ProgramActionTransaction.ProgramAction redirectProjectile(
            Object projectileReference,
            ProgramDirection direction
    ) {
        var normalized = normalized(direction);
        return new ProgramActionTransaction.ProgramAction() {
            private Projectile projectile;

            @Override
            public void validate() {
                requireCasterReady(Skills.VECTOR_REFLECTION.get());
                if (!(projectileReference instanceof Projectile value)
                        || !sameUsableLevel(value)) {
                    throw new IllegalArgumentException("Projectile target is invalid");
                }
                projectile = value;
                requireEntityInRange(projectile, MAX_ACTION_RANGE);
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                var previousVelocity = projectile.getDeltaMovement();
                var speed = Math.clamp(previousVelocity.length(), 0.5, 4.0);
                var previousOwner = projectile.getOwner();
                charge(Skills.VECTOR_REFLECTION.get(), 8.0f + (float) speed * 2.0f);
                projectile.setOwner(player);
                VectorProjectileStateAdapter.applyRedirect(
                        projectile, normalized.scale(speed), previousOwner);
                return () -> {
                    if (!sameUsableLevel(projectile)) return;
                    projectile.setOwner(previousOwner);
                    VectorProjectileStateAdapter.applyRedirect(
                            projectile, previousVelocity, player);
                };
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction displaceTarget(
            ProgramFactor target,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    ) {
        return switch (target) {
            case ProgramFactor.Entity entity -> displaceEntity(entity, direction, strength);
            case ProgramFactor.Vector block -> displaceBlock(block.value(), direction, strength);
            case ProgramFactor.Empty ignored -> throw new ProgramActionFailure(ProgramVmDiagnostic.NO_SIGHT_TARGET, null);
            default -> throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED, null);
        };
    }

    private ProgramActionTransaction.ProgramAction displaceEntity(
            ProgramFactor.Entity entityReference,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;
            private Vec3 targetPosition;

            @Override
            public void validate() {
                requireCasterReady(Skills.VECTOR_ACCEL.get());
                target = requireMovableEntity(level().getEntity(entityReference.id()));
                requireEntityInRange(target, MAX_ACTION_RANGE);
                requireFriendlyMovement(target);
                if (target.isPassenger() || target.isVehicle()) {
                    throw new IllegalArgumentException("Mounted entity displacement is not supported");
                }
                targetPosition = target.position().add(vector(direction).scale(displacementRange(strength)));
                requirePositionInRange(targetPosition, MAX_ACTION_RANGE);
                requireEntityMovementDestination(target, targetPosition);
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                    throw new IllegalStateException("Target rejected forced movement");
                }
                charge(Skills.VECTOR_ACCEL.get(), displacementCost(strength));
                var movement = AcceleratorEntityMovementRuntime.start(
                        player, target, targetPosition, entityMovementSpeed(strength));
                return movement::rollback;
            }
        };
    }

    private ProgramActionTransaction.ProgramAction displaceBlock(
            ProgramVector block,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private BlockPos sourcePos;
            private BlockPos destinationPos;
            private BlockState sourceState;

            @Override
            public void validate() {
                requireCasterReady(Skills.KINETIC_ENERGY_APPLIED.get());
                if (!DestroyBlocksSetting.canDestroyBlocks(
                        player, Skills.KINETIC_ENERGY_APPLIED.get())) {
                    throw new IllegalStateException("Kinetic block operations are disabled");
                }
                requirePositionInRange(new Vec3(block.x(), block.y(), block.z()), MAX_ACTION_RANGE + 1);
                sourcePos = BlockPos.containing(block.x(), block.y(), block.z());
                requireBlockInRange(sourcePos, MAX_ACTION_RANGE);
                destinationPos = blockDisplacementDestination(sourcePos, direction, blockDisplacementRange(strength));
                requireBlockInRange(destinationPos, MAX_ACTION_RANGE);
                requireEditableBlock(sourcePos);
                requireEditableBlock(destinationPos);
                sourceState = level().getBlockState(sourcePos);
                if (sourceState.isAir()) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_SOURCE_AIR, "target", null);
                }
                if (sourceState.hasBlockEntity()
                        || sourceState.getDestroySpeed(level(), sourcePos) < 0.0f
                        || sourceState.is(Blocks.MOVING_PISTON)) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_SOURCE_IMMOVABLE, "target", null);
                }
                if (!level().getBlockState(destinationPos).isAir()) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_OCCUPIED, "direction", null);
                }
                if (!sourceState.canSurvive(level(), destinationPos)) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_UNSUPPORTED, "direction", null);
                }
                if (!level().getEntities(null, new AABB(destinationPos)).isEmpty()) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_ENTITY, "direction", null);
                }
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                if (!level().getBlockState(sourcePos).equals(sourceState)
                        || !level().getBlockState(destinationPos).isAir()) {
                    throw new IllegalStateException("Block displacement target changed before execution");
                }
                charge(Skills.KINETIC_ENERGY_APPLIED.get(), blockDisplacementCost(strength));
                var movement = AcceleratorBlockDisplacementRuntime.start(
                        player,
                        sourcePos,
                        destinationPos,
                        sourceState,
                        blockMovementSpeed(strength)
                );
                return movement::rollback;
            }
        };
    }

    static BlockPos blockDisplacementDestination(BlockPos source, ProgramDirection direction, double distance) {
        var center = Vec3.atCenterOf(source);
        var unit = vector(direction);
        var destination = BlockPos.containing(center.add(unit.scale(distance)));
        // Snapping to the grid can add up to sqrt(3)/2 blocks to the travel.
        return source.distSqr(destination) <= distance * distance
                ? destination : BlockPos.containing(center.add(unit.scale(distance - 1)));
    }

    @Override
    public StructureOperation extractStructure(ProgramBlockPosition host, int tier, int budget) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        if (pendingExtraction == null && pendingExtractionTransaction == null) {
            var seed = requireStructureHost(host);
            var result = StructureProgramActions.execute(player, Skills.KINETIC_THROW.get(),
                STRUCTURE_EXTRACT_COST * costMultiplier,
                () -> VectorStructureService.programExtract(player, seed, tier, budget),
                value -> value.status() == VectorStructureService.ProgramStatus.COMPLETED
                            || value.status() == VectorStructureService.ProgramStatus.PENDING);
            if (result.status() != VectorStructureService.ProgramStatus.COMPLETED
                    && result.status() != VectorStructureService.ProgramStatus.PENDING) {
                return StructureOperation.result(operationResult(result));
            }
            pendingExtraction = VectorStructureService.diagnostic(player)
                    .map(state -> state.reference()).orElse(null);
            pendingExtractionTransaction = VectorStructureService.pendingProgramCapture(player).orElse(null);
            pendingExtractionHost = (ServerLevel) player.level();
            captureMonitor.track(Optional.ofNullable(pendingExtractionTransaction));
            pendingExtractionTier = tier;
            extractionDeadline = player.level().getGameTime() + (StructureCaptureExtractions.enabled() ? 800 : 400);
            if (pendingExtraction == null && pendingExtractionTransaction == null) {
                return StructureOperation.rejected("capture_session_unavailable");
            }
        }
        if (pendingExtractionHost != player.level()) {
            clearPendingExtraction();
            return StructureOperation.rejected("capture_host_changed");
        }
        var captureFailure = captureMonitor.pollFailure(id -> StructureCaptureExtractions.poll(pendingExtractionHost, player, id));
        if (captureFailure.isPresent()) {
            clearPendingExtraction();
            return StructureOperation.result(captureFailure.get());
        }
        var state = VectorStructureService.diagnostic(player).orElse(null);
        if (state == null || player.level().getGameTime() > extractionDeadline
                || pendingExtraction != null && !pendingExtraction.equals(state.reference())) {
            clearPendingExtraction();
            return StructureOperation.rejected("capture_session_ended");
        }
        if (pendingExtraction == null) pendingExtraction = state.reference();
        var reference = pendingExtraction;
        if (reference != null && pendingExtractionHandle == null) {
            pendingExtractionHandle = StructureCaptureExtractions.owned(player, reference).orElse(null);
        }
        if (reference == null || state.stage() == VectorStructureService.Stage.CAPTURING
                || state.stage() == VectorStructureService.Stage.AWAITING_PHYSICS
                || org.academy.api.common.structure.StructureDynamics.motion(
                        (ServerLevel) player.level(), reference).isEmpty()) {
            return StructureOperation.result(ProgramStructureOperationResult.pending("capture_pending"));
        }
        var extraction = ProgramStructureExtraction.poll(player, reference);
        if (extraction.status() == ProgramStructureOperationResult.Status.PENDING) {
            return StructureOperation.result(extraction);
        }
        if (extraction.status() != ProgramStructureOperationResult.Status.COMPLETED) {
            clearPendingExtraction();
            return StructureOperation.result(extraction);
        }
        pendingExtraction = null;
        pendingExtractionTransaction = null;
        pendingExtractionHost = null;
        pendingExtractionHandle = null;
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            subLevelControls.recordKineticCapture(reference, pendingExtractionTier);
        }
        return StructureOperation.structure(programReference(reference),
                ProgramStructureOperationResult.completed("committed", reference));
    }

    @Override
    public StructureOperation controlStructure(ProgramStructureReference structure) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        Objects.requireNonNull(structure, "structure");
        if (SubLevelStructureRefs.isSubLevel(structure.reference())) {
            return StructureProgramActions.execute(player, Skills.KINETIC_THROW.get(),
                    STRUCTURE_CONTROL_COST * costMultiplier,
                    () -> controlSubLevelStructure(structure),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        var result = StructureProgramActions.execute(player, Skills.KINETIC_THROW.get(),
                STRUCTURE_CONTROL_COST * costMultiplier,
                () -> VectorStructureService.programControl(
                player, structure.reference(), structure.runtimeId()),
                value -> value.status() == VectorStructureService.ProgramStatus.COMPLETED);
        if (result.status() != VectorStructureService.ProgramStatus.COMPLETED) {
            return StructureOperation.result(operationResult(result));
        }
        var session = VectorStructureService.session(player).orElse(null);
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
    public ProgramStructureOperationResult finishStructureMovement(ProgramStructureControl control) {
        var status = structureControlStatus(control);
        if (status.status() != ProgramStructureOperationResult.Status.COMPLETED) return status;
        if (SubLevelStructureRefs.isSubLevel(control.reference())) return subLevelControls.stopMovement(control);
        return operationResult(VectorStructureService.programStopMove(player, control.reference(), control.controlId()));
    }

    @Override
    public ProgramStructureOperationResult structureControlStatus(ProgramStructureControl control) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        var rejection = validateControl(control);
        return rejection == null ? org.academy.internal.common.ability.program.ProgramStructureControlChecks.inspect(player, control, MAX_ACTION_RANGE)
                : ProgramStructureOperationResult.rejected(rejection);
    }

    @Override
    public StructureOperation moveStructure(ProgramStructureControl control,
                                            @Nullable ProgramWorldPosition target,
                                            @Nullable ProgramStructureAnchor anchor,
                                            double seconds) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        var rejection = validateControl(control);
        if (rejection != null) return StructureOperation.rejected(rejection);
        if (SubLevelStructureRefs.isSubLevel(control.reference())) {
            return StructureProgramActions.execute(player, Skills.KINETIC_THROW.get(),
                    STRUCTURE_MOVE_COST * costMultiplier,
                    () -> moveSubLevelStructure(control, target, anchor, seconds),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        var destination = resolveMoveTarget(control, target, anchor);
        if (destination == null) return StructureOperation.rejected("move_target_unavailable");
        if (!Double.isFinite(seconds) || seconds < 0.1 || seconds > MAXIMUM_MOVE_SECONDS) {
            return StructureOperation.rejected("invalid_duration");
        }
        var result = StructureProgramActions.execute(player, Skills.KINETIC_THROW.get(),
                STRUCTURE_MOVE_COST * costMultiplier,
                () -> VectorStructureService.programMove(player, control.reference(),
                control.controlId(), destination, (long) Math.ceil(seconds * 20.0)),
                value -> value.status() == VectorStructureService.ProgramStatus.COMPLETED);
        return StructureOperation.result(operationResult(result));
    }

    @Override
    public StructureOperation rotateStructure(ProgramStructureControl control,
                                              @Nullable ProgramStructurePose pose) {
        return StructureOperation.result(rotateOrientation(control, pose).result());
    }

    @Override
    public Operation rotateOrientation(ProgramStructureControl control, @Nullable ProgramStructurePose pose) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        return orientationControls.rotate(control, pose, Skills.KINETIC_THROW.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public Operation resetOrientation(ProgramStructureControl control, ResetRequest request) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        return orientationControls.reset(control, request, Skills.KINETIC_THROW.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public Operation spinStructure(ProgramStructureControl control, SpinRequest request) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        return orientationControls.spin(control, request, Skills.KINETIC_THROW.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public Operation orientationStatus(ProgramStructureControl control, UUID operationId) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        return orientationControls.status(control, operationId);
    }

    @Override public java.util.Optional<ProgramVector> defaultStructureDisplacement() {
        var look = player.getLookAngle().scale(3);
        return java.util.Optional.of(new ProgramVector(look.x, look.y, look.z));
    }

    @Override public Operation moveStructures(java.util.List<ProgramStructureReference> structures, org.academy.api.common.ability.program.ProgramStructureMoveRequest request) {
        return groupControls.moveStructures(structures, request);
    }

    @Override public Operation rotateStructures(java.util.List<ProgramStructureReference> structures, ProgramStructurePose pose) {
        return groupControls.rotateStructures(structures, pose);
    }
    @Override public Operation resetStructures(java.util.List<ProgramStructureReference> structures, ResetRequest request) {
        return groupControls.resetStructures(structures, request);
    }
    @Override public Operation spinStructures(java.util.List<ProgramStructureReference> structures, SpinRequest request) {
        return groupControls.spinStructures(structures, request);
    }
    @Override public Operation structureGroupStatus(UUID receipt) { return groupControls.structureGroupStatus(receipt); }
    @Override public void closeStructureGroups() { groupControls.closeStructureGroups(); }

    @Override
    public void closeOrientationCommands() {
        orientationControls.close();
        clearPendingExtraction();
    }

    private void clearPendingExtraction() {
        if (pendingExtractionTransaction != null && pendingExtractionHost != null) {
            VectorStructureService.cancelProgramCapture(player, pendingExtractionTransaction);
            StructureCaptureExtractions.cancel(pendingExtractionHost, player, pendingExtractionTransaction);
        }
        if (pendingExtractionHandle != null) StructureCaptureExtractions.release(pendingExtractionHandle);
        pendingExtraction = null;
        pendingExtractionTransaction = null;
        pendingExtractionHost = null;
        pendingExtractionHandle = null;
        captureMonitor.track(Optional.empty());
    }

    @Override
    public StructureOperation launchStructure(ProgramStructureControl control,
                                              ProgramDirection direction,
                                              AcceleratorProgramStrength strength) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        var rejection = validateControl(control);
        if (rejection != null) return StructureOperation.rejected(rejection);
        if (SubLevelStructureRefs.isSubLevel(control.reference())) {
            return StructureProgramActions.execute(player, Skills.KINETIC_THROW.get(),
                    STRUCTURE_LAUNCH_COST * costMultiplier,
                    () -> launchSubLevelStructure(control, direction, strength),
                    operation -> operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED);
        }
        var normalized = normalized(direction);
        var result = StructureProgramActions.execute(player, Skills.KINETIC_THROW.get(),
                STRUCTURE_LAUNCH_COST * costMultiplier,
                () -> VectorStructureService.programLaunch(player, control.reference(),
                control.controlId(), normalized, launchSpeedScale(strength)),
                value -> value.status() == VectorStructureService.ProgramStatus.COMPLETED);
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
        var result = VectorStructureService.programRelease(player, control.reference(), control.controlId());
        return StructureOperation.result(operationResult(result));
    }

    @Override
    public StructureOperation staticizeStructure(ProgramStructureReference structure,
                                                 @Nullable ProgramBlockPosition target) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        Objects.requireNonNull(structure, "structure");
        if (SubLevelStructureRefs.isSubLevel(structure.reference())) {
            return StructureOperation.result(subLevelControls.staticize(structure, target));
        }
        var cells = VectorStructureService.session(player)
                .filter(session -> session.reference().equals(structure.reference()))
                .map(VectorStructureService.Session::capturedCells)
                .orElse(List.of());
        return StructureOperation.result(StructureStaticizationRunner.staticize(
                player, structure, target, cells));
    }

    private StructureOperation controlSubLevelStructure(ProgramStructureReference structure) {
        var acquisition = subLevelControls.acquire(structure);
        if (acquisition.control() == null) return StructureOperation.result(acquisition.result());
        issuedControls.put(acquisition.control().controlId(), acquisition.control());
        return StructureOperation.control(acquisition.control(), acquisition.result());
    }

    private StructureOperation moveSubLevelStructure(ProgramStructureControl control,
                                                      @Nullable ProgramWorldPosition target,
                                                      @Nullable ProgramStructureAnchor anchor,
                                                      double seconds) {
        return StructureOperation.result(subLevelControls.move(control, target, anchor, seconds));
    }

    private StructureOperation launchSubLevelStructure(ProgramStructureControl control,
                                                       ProgramDirection direction,
                                                       AcceleratorProgramStrength strength) {
        var speed = org.academy.internal.common.ability.accelerator.skills.lv3.KineticThrow.throwSpeed(
                Skills.KINETIC_THROW.get().hasProficiencyMilestone(player, 3)) * launchSpeedScale(strength);
        return StructureOperation.result(subLevelControls.launch(control, normalized(direction), speed));
    }

    @Override
    public Optional<ProgramWorldPosition> positionOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity)
                || !sameUsableLevel(entity)
                || entity.distanceToSqr(player) > MAX_QUERY_RANGE * MAX_QUERY_RANGE) {
            return Optional.empty();
        }
        return Optional.of(worldPosition(entity.position()));
    }

    @Override
    public Optional<ProgramDirection> lookDirectionOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity)
                || !sameUsableLevel(entity)
                || entity.distanceToSqr(player) > MAX_QUERY_RANGE * MAX_QUERY_RANGE) {
            return Optional.empty();
        }
        var look = entity.getLookAngle();
        if (!isFiniteNonZero(look)) return Optional.empty();
        return Optional.of(new ProgramDirection(look.x, look.y, look.z));
    }

    @Override
    public List<?> entitiesAround(ProgramWorldPosition center, double radius) {
        var origin = requireLocalPosition(center);
        var boundedRadius = requireQueryRange(radius);
        return level().getEntities(
                        player,
                        new AABB(origin, origin).inflate(boundedRadius),
                        entity -> entity.isAlive()
                                && !entity.isRemoved()
                                && !entity.isSpectator()
                                && !PvpSetting.shouldPrevent(player, entity)
                                && ServerProgramTargetResolver.isWithinRadius(
                                origin, entity.position(), boundedRadius)
                ).stream()
                .sorted(Comparator.comparing(entity -> entity.getUUID().toString()))
                .limit(MAX_QUERY_RESULTS)
                .toList();
    }

    @Override
    public Optional<ProgramBlockPosition> raycastBlock(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        var start = requireLocalPosition(origin);
        var distance = requireQueryRange(maximumDistance);
        var end = start.add(normalized(direction).scale(distance));
        var hit = level().clip(new ClipContext(
                start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) return Optional.empty();
        var block = hit.getBlockPos();
        return Optional.of(new ProgramBlockPosition(
                level().dimension().identifier(), block.getX(), block.getY(), block.getZ()));
    }

    @Override
    public Optional<Object> raycastEntity(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        var start = requireLocalPosition(origin);
        var distance = requireQueryRange(maximumDistance);
        var fullEnd = start.add(normalized(direction).scale(distance));
        var end = WorldBlockTargets.clip(player, start, fullEnd, ClipContext.Block.COLLIDER).position();
        var hit = ProjectileUtil.getEntityHitResult(
                level(),
                player,
                start,
                end,
                new AABB(start, end).inflate(1.0),
                entity -> entity != player
                        && entity.isAlive()
                        && !entity.isRemoved()
                        && !entity.isSpectator()
                        && !PvpSetting.shouldPrevent(player, entity)
                        && entity.isPickable(),
                0.3f
        );
        return hit == null ? Optional.empty() : Optional.of(hit.getEntity());
    }

    private ProgramActionTransaction.ProgramAction impactAction(
            PositionSupplier position,
            ProgramDirection direction,
            int level,
            ConfiguredShockwave configuredShockwave
    ) {
        var normalized = normalized(direction);
        var cost = level * 10.0f;
        if (configuredShockwave != null) {
            cost = ProgramPowerScale.cost(cost, configuredShockwave.power());
        }
        impactBatch.add(cost * costMultiplier);
        return new ProgramActionTransaction.ProgramAction() {
            private Vec3 center;

            @Override
            public void validate() {
                if (configuredShockwave == null) {
                    requireCasterReady(Skills.KINETIC_ENERGY_APPLIED.get());
                } else {
                    requireCasterLearned(Skills.KINETIC_ENERGY_APPLIED.get());
                }
                center = Objects.requireNonNull(position.get(), "Impact position");
                requirePositionInRange(center, MAX_ACTION_RANGE);
                var block = BlockPos.containing(center);
                if (!level().hasChunkAt(block)
                        || !level().getWorldBorder().isWithinBounds(block)) {
                    throw new IllegalArgumentException("Impact position is not loaded or in bounds");
                }
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                if (!impactBatch.reserve(player)) {
                    throw new IllegalStateException("Insufficient CP for kinetic shockwave batch");
                }
                var executed = configuredShockwave == null
                        ? KineticEnergyApplied.Server.executeReservedProgramImpact(
                        player, center, normalized, level)
                        : KineticEnergyApplied.Server.executeConfiguredProgramImpact(
                        player,
                        center,
                        normalized,
                        configuredShockwave.power(),
                        configuredShockwave.destroyBlocks(),
                        configuredShockwave.radius()
                );
                if (!executed) {
                    throw new IllegalStateException("Kinetic shockwave was rejected");
                }
                return ProgramActionTransaction.Undo.NONE;
            }
        };
    }

    private void requireCasterReady(Skill skill) {
        if (!player.isAlive()
                || player.hasDisconnected()
                || player.isSpectator()
                || !skill.isEnabled(player)) {
            throw new IllegalStateException("Required accelerator skill is unavailable");
        }
    }

    private void requireCasterLearned(Skill skill) {
        if (!player.isAlive()
                || player.hasDisconnected()
                || player.isSpectator()
                || skill.getRuntimeData(player).isEmpty()) {
            throw new IllegalStateException("Required accelerator skill is unavailable");
        }
    }

    private Entity requireMovableEntity(Object value) {
        if (!(value instanceof Entity entity) || !sameUsableLevel(entity)) {
            throw new IllegalArgumentException("Entity target is invalid");
        }
        return entity;
    }

    private void requireFriendlyMovement(Entity target) {
        if (target != player
                && target instanceof LivingEntity living
                && CtaFriendlyFireWhitelist.shouldProtect(player, living)) {
            throw new IllegalArgumentException("Friendly-fire policy protects the target");
        }
    }

    private void requireEntityInRange(Entity entity, double range) {
        if (entity.distanceToSqr(player) > range * range) {
            throw new IllegalArgumentException("Entity target is outside program range");
        }
    }

    private void requirePositionInRange(Vec3 position, double range) {
        if (position.distanceToSqr(player.position()) > range * range) {
            throw new IllegalArgumentException("Position is outside program range");
        }
    }

    private void requireBlockInRange(BlockPos position, double range) {
        if (Vec3.atCenterOf(position).distanceToSqr(player.position()) > range * range) {
            throw new IllegalArgumentException("Block is outside program range");
        }
    }

    private void requireEntityMovementDestination(Entity entity, Vec3 destination) {
        var block = BlockPos.containing(destination);
        var moved = entity.getBoundingBox().move(destination.subtract(entity.position()));
        if (!level().hasChunkAt(block)
                || !level().getWorldBorder().isWithinBounds(moved)) {
            throw new IllegalArgumentException("Entity movement destination is unavailable");
        }
    }

    private void requireEditableBlock(BlockPos position) {
        if (position.getY() < level().getMinY()
                || position.getY() >= level().getMaxY()
                || !level().hasChunkAt(position)
                || !level().getWorldBorder().isWithinBounds(position)
                || !level().mayInteract(player, position)) {
            throw new IllegalArgumentException("Block position is not editable");
        }
    }

    private void charge(Skill skill, float cost) {
        if (!AbilitySystemServer.getSystem(player).tryTimedOccupation(
                player, cost * costMultiplier, skill)) {
            throw new IllegalStateException("Insufficient CP for accelerator program action");
        }
    }

    private static float requireCostMultiplier(float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier <= 0.0f) {
            throw new IllegalArgumentException("Program cost multiplier must be positive");
        }
        return multiplier;
    }

    private void setVelocity(Entity entity, Vec3 velocity) {
        EntityMotionGuard.runWithMotionSource(player, () -> entity.setDeltaMovement(velocity));
        entity.hurtMarked = true;
        entity.resetFallDistance();
        if (entity instanceof ServerPlayer targetPlayer) {
            targetPlayer.connection.send(new ClientboundSetEntityMotionPacket(targetPlayer));
        }
    }

    private boolean sameUsableLevel(Entity entity) {
        return entity.level() == level() && entity.isAlive() && !entity.isRemoved();
    }

    private Vec3 requireLocalPosition(ProgramWorldPosition position) {
        Objects.requireNonNull(position, "position");
        if (!position.dimension().equals(level().dimension().identifier())) {
            throw new IllegalArgumentException("Position is in another dimension");
        }
        var value = new Vec3(position.x(), position.y(), position.z());
        if (!Double.isFinite(value.x)
                || !Double.isFinite(value.y)
                || !Double.isFinite(value.z)) {
            throw new IllegalArgumentException("Position is not finite");
        }
        requirePositionInRange(value, MAX_QUERY_RANGE);
        return value;
    }

    private BlockPos requireLocalBlock(ProgramBlockPosition position) {
        Objects.requireNonNull(position, "position");
        if (!position.dimension().equals(level().dimension().identifier())) {
            throw new IllegalArgumentException("Block is in another dimension");
        }
        return new BlockPos(position.x(), position.y(), position.z());
    }

    private BlockPos requireStructureHost(ProgramBlockPosition block) {
        if (block == null) {
            throw new IllegalArgumentException("Structure host block is missing");
        }
        var center = targets.requireLocalPosition(new ProgramWorldPosition(
                block.dimension(), block.x() + 0.5, block.y() + 0.5, block.z() + 0.5));
        if (center.distanceToSqr(player.position()) > MAX_ACTION_RANGE * MAX_ACTION_RANGE) {
            throw new IllegalArgumentException("Structure host block is outside program range");
        }
        var position = new BlockPos(block.x(), block.y(), block.z());
        if (!level().hasChunkAt(position) || !level().isInWorldBounds(position)) {
            throw new IllegalArgumentException("Structure host block is unavailable");
        }
        return position;
    }

    private ProgramStructureReference programReference(StructureRef reference) {
        var handle = StructureSpaces.resolve(level().getServer(), reference).orElseThrow(() ->
                new IllegalStateException("Committed structure handle is unavailable"));
        return new ProgramStructureReference(reference, handle.runtimeId());
    }

    private static ProgramStructureOperationResult operationResult(VectorStructureService.ProgramResult result) {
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
            var state = StructureDynamics.motion(level(), control.reference()).orElse(null);
            if (state == null) return null;
            anchorWorld = state.pose().localToWorldPoint(Vec3.atCenterOf(anchor.localPosition()));
            point = anchorWorld;
        }
        if (target != null) {
            point = targets.requireLocalPosition(target);
        }
        if (point == null) return null;
        if (anchorWorld != null && target != null) {
            var state = StructureDynamics.motion(level(), control.reference()).orElse(null);
            if (state == null) return null;
            var center = state.pose().localToWorldPoint(state.localCenterOfMass());
            point = point.add(center.subtract(anchorWorld));
        }
        if (point.distanceToSqr(player.position()) > MAX_ACTION_RANGE * MAX_ACTION_RANGE) return null;
        return point;
    }

    private static double launchSpeedScale(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 0.5;
            case STANDARD -> 1.0;
            case MAXIMUM -> 1.5;
        };
    }

    private ProgramWorldPosition worldPosition(Vec3 position) {
        return new ProgramWorldPosition(
                level().dimension().identifier(), position.x, position.y, position.z);
    }

    private ServerLevel level() {
        return player.level();
    }

    private static double requireQueryRange(double range) {
        if (!Double.isFinite(range) || range < 0.0 || range > MAX_QUERY_RANGE) {
            throw new IllegalArgumentException("Query range is outside the allowed limit");
        }
        return range;
    }

    private static Vec3 vector(ProgramDirection direction) {
        Objects.requireNonNull(direction, "direction");
        return new Vec3(direction.x(), direction.y(), direction.z());
    }

    private static Vec3 normalized(ProgramDirection direction) {
        var result = vector(direction);
        if (!isFiniteNonZero(result)) {
            throw new IllegalArgumentException("Direction is invalid");
        }
        return result.normalize();
    }

    private static boolean isFiniteNonZero(Vec3 value) {
        return value != null
                && Double.isFinite(value.x)
                && Double.isFinite(value.y)
                && Double.isFinite(value.z)
                && value.lengthSqr() > 1.0E-12;
    }

    private static double vectorImpulse(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 0.4;
            case STANDARD -> 0.8;
            case MAXIMUM -> 1.2;
        };
    }

    private static float vectorCost(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 5.0f;
            case STANDARD -> 10.0f;
            case MAXIMUM -> 20.0f;
        };
    }

    private static double displacementRange(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 4.0;
            case STANDARD -> 8.0;
            case MAXIMUM -> 16.0;
        };
    }

    private static float displacementCost(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 8.0f;
            case STANDARD -> 16.0f;
            case MAXIMUM -> 30.0f;
        };
    }

    private static double entityMovementSpeed(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 0.35;
            case STANDARD -> 0.7;
            case MAXIMUM -> 1.2;
        };
    }

    private static double blockDisplacementRange(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 2.0;
            case STANDARD -> 4.0;
            case MAXIMUM -> 8.0;
        };
    }

    private static float blockDisplacementCost(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 20.0f;
            case STANDARD -> 40.0f;
            case MAXIMUM -> 80.0f;
        };
    }

    private static double blockMovementSpeed(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 0.65;
            case STANDARD -> 0.9;
            case MAXIMUM -> 1.15;
        };
    }

    static int impactLevel(AcceleratorProgramStrength strength) {
        return switch (Objects.requireNonNull(strength, "strength")) {
            case CONTROLLED -> 1;
            case STANDARD -> 2;
            case MAXIMUM -> 3;
        };
    }

    private static final class ImpactBatch {
        private final ArrayList<Float> costs = new ArrayList<>();
        private boolean reserved;

        private void add(float cost) {
            if (reserved) throw new IllegalStateException("Cannot extend a reserved impact batch");
            costs.add(cost);
        }

        private boolean reserve(ServerPlayer player) {
            if (reserved) return true;
            if (!KineticEnergyApplied.Server.tryReserveProgramImpactCosts(player, costs)) return false;
            reserved = true;
            return true;
        }
    }

    private record ConfiguredShockwave(float power, boolean destroyBlocks, int radius) {
    }

    @FunctionalInterface
    private interface PositionSupplier {
        Vec3 get();
    }
}
