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
import org.academy.api.common.ability.program.ProgramStructureMoveRequest;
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
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.ProgramProjectionIndex;
import org.academy.internal.common.ability.program.CheckedProgramTarget;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.internal.common.ability.program.ProgramStructureCaptureMonitor;
import org.academy.internal.common.ability.program.StructureProgramActions;
import org.academy.internal.common.ability.program.SubLevelProgramControl;
import org.academy.internal.common.ability.program.ProgramOrientationControl;
import org.academy.internal.common.ability.program.StructureStaticizationRunner;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.jspecify.annotations.NonNull;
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
    public static final int MAX_QUERY_RESULTS = ProgramFactor.Collection.MAX_MEMBERS;
    private static final float STRUCTURE_EXTRACT_COST = 30.0f;
    private static final float STRUCTURE_CONTROL_COST = 10.0f;
    private static final float STRUCTURE_MOVE_COST = 5.0f;
    private static final float STRUCTURE_LAUNCH_COST = 15.0f;
    private static final double MAXIMUM_MOVE_SECONDS = 10.0;

    private final ServerPlayer player;
    private final float costMultiplier;
    private final ImpactBatch impactBatch = new ImpactBatch();
    private final ServerProgramTargetResolver targets;
    private final ProgramReach actionReach;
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
    public @NonNull ProgramTargetResolver targetResolver() {
        return targets;
    }

    public ServerAcceleratorProgramRuntime(ServerPlayer player) {
        this(player, 1.0f);
    }

    public ServerAcceleratorProgramRuntime(ServerPlayer player, float costMultiplier) {
        this.player = Objects.requireNonNull(player, "player");
        this.costMultiplier = requireCostMultiplier(costMultiplier);
        targets = new ServerProgramTargetResolver(player, AcceleratorProgramNodeCatalog.ACCELERATOR, MAX_QUERY_RESULTS);
        actionReach = ProgramReach.action(player, AcceleratorProgramNodeCatalog.ACCELERATOR);
        subLevelControls = new SubLevelProgramControl(player, runtimeToken, actionReach);
        orientationControls = new ProgramOrientationControl(player, actionReach, this::validateOrientationControl);
        groupControls = new org.academy.internal.common.ability.program.ServerStructureGroupControl(player, actionReach, Skills.KINETIC_THROW.get(),
                (STRUCTURE_CONTROL_COST + STRUCTURE_MOVE_COST) * costMultiplier,
                () -> requireCasterReady(Skills.KINETIC_THROW.get()), reference -> null, reference -> org.academy.internal.common.ability.program.ServerStructureGroupMovement.Profile.kinetic(subLevelControls.kineticTier(reference.reference())));
    }

    @Override
    public @NonNull Object caster() {
        return player;
    }

    @Override
    public ProgramActionTransaction.ProgramAction separateEntity(Object entityReference) {
        var binding = entityReference instanceof ProgramProjection projection
                ? CheckedProgramTarget.projected(player, projection) : null;
        return new ProgramActionTransaction.ProgramAction() {
            private LivingEntity target;

            @Override
            public void validate() {
                requireCasterLearned(Skills.CROSSING_THE_ABYSS.get());
                if (!((binding == null ? entityReference : binding.entity()) instanceof LivingEntity living)
                        || !(binding == null ? CrossingTheAbyss.Server.canSeparate(player, living, true)
                        : binding.within(() -> CrossingTheAbyss.Server.canSeparate(player, living, true)))) {
                    throw new IllegalArgumentException("Soul separation target is unavailable");
                }
                target = living;
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                var handle = binding == null ? CrossingTheAbyss.Server.tryProgramSeparation(player, target, costMultiplier)
                        : binding.within(() -> CrossingTheAbyss.Server.tryProgramSeparation(player, target, costMultiplier));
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
        return guardEntities(targets, java.util.Map.of());
    }

    ProgramActionTransaction.ProgramAction guardEntities(ProgramFactor.Collection targets,
            java.util.Map<LivingEntity, PrecisionTarget> projected) {
        return new ProgramActionTransaction.ProgramAction() {
            private List<LivingEntity> subjects = List.of();

            @Override
            public void validate() {
                requireCasterLearned(Skills.WHITE_WING.get());
                if (targets.values().isEmpty()) return;
                subjects = targets.values().stream()
                        .filter(ProgramFactor.Entity.class::isInstance).map(ProgramFactor.Entity.class::cast)
                        .map(reference -> player.level().getEntity(reference.id()))
                        .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).toList();
                if (!projected.isEmpty()) {
                    if (projected.values().stream().anyMatch(binding -> !binding.valid())) throw ProgramProjection.unavailable();
                    var combined = new java.util.LinkedHashSet<>(subjects);
                    combined.addAll(projected.keySet());
                    subjects = List.copyOf(combined);
                }
                var result = WhiteWingActionsRuntime.checkGuard(player, subjects, costMultiplier, projected);
                if (result != AbilityCastResult.ACCEPTED) {
                    var diagnostic = switch (result) {
                        case INVALID_TARGET -> ProgramVmDiagnostic.TARGET_INVALID;
                        case INSUFFICIENT_CP -> ProgramVmDiagnostic.INSUFFICIENT_CP;
                        default -> ProgramVmDiagnostic.ACTION_UNAVAILABLE;
                    };
                    throw new ProgramActionFailure(diagnostic, "white_wing_guard");
                }
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                if (subjects.isEmpty()) return ProgramActionTransaction.Undo.NONE;
                var handle = WhiteWingActionsRuntime.tryGuard(player, subjects, costMultiplier, projected);
                if (handle == null) throw new ProgramActionFailure(ProgramVmDiagnostic.NATIVE_CAST_REJECTED, "white_wing_guard");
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
            public ProgramActionTransaction.@NonNull Undo apply() {
                var handle = WhiteWingActionsRuntime.tryAction(player, action, null, costScale, damageScale);
                if (handle == null) throw new IllegalStateException("White-wing action was rejected");
                return handle::stop;
            }
        };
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
    public List<?> incomingProjectiles() {
        return incomingProjectiles(player, Double.POSITIVE_INFINITY);
    }

    public static List<Projectile> incomingProjectiles(ServerPlayer player, double radius) {
        var center = player.getBoundingBox().getCenter();
        if (org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)) {
            if (Double.isNaN(radius) || radius < 0.0) return List.of();
            var effectiveRadius = Double.isInfinite(radius) ? Double.MAX_VALUE : radius;
            var level = player.level();
            var area = ProgramReach.query(player).resolve();
            var localRadius = Math.min(effectiveRadius, Math.max(128.0, area.maximumRadius()));
            var matches = new java.util.ArrayList<>(level.getEntitiesOfClass(Projectile.class,
                    new AABB(center, center).inflate(localRadius),
                    projectile -> isIncomingProjectile(player, center, projectile)
                            && center.distanceToSqr(projectile.position()) <= localRadius * localRadius
                            && (area.contains(projectile.position())
                                    || ProgramProjection.loaded(level, projectile.blockPosition()) != null
                                            && level.mayInteract(player, projectile.blockPosition()))));
            if (effectiveRadius > localRadius) {
                ProgramProjectionIndex.distant(player, level, center, localRadius, effectiveRadius, Projectile.class, entity -> {
                    if (entity instanceof Projectile projectile && isIncomingProjectile(player, center, projectile)
                            && ProgramProjection.loaded(level, projectile.blockPosition()) != null
                            && level.mayInteract(player, projectile.blockPosition())) {
                        matches.add(projectile);
                    }
                    return matches.size() < MAX_QUERY_RESULTS * 4;
                });
            }
            return matches.stream()
                    .sorted(Comparator.comparing(projectile -> projectile.getUUID().toString()))
                    .limit(MAX_QUERY_RESULTS)
                    .toList();
        }
        return ProgramReach.query(player).resolve().entities(player, Projectile.class, radius,
                        projectile -> isIncomingProjectile(player, center, projectile)
                ).stream()
                .sorted(Comparator.comparing(projectile -> projectile.getUUID().toString()))
                .limit(MAX_QUERY_RESULTS)
                .toList();
    }

    private static boolean isIncomingProjectile(ServerPlayer player, Vec3 center, Projectile projectile) {
        return projectile.isAlive()
                && !projectile.isRemoved()
                && projectile.getOwner() != player
                && isFiniteNonZero(projectile.getDeltaMovement())
                && projectile.getDeltaMovement().dot(
                        center.subtract(projectile.getBoundingBox().getCenter())) > 0.0;
    }

    @Override
    public ProgramActionTransaction.ProgramAction applyVector(
            Object entityReference,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    ) {
        var impulse = vector(direction).scale(vectorImpulse(strength));
        var initialProjection = entityReference instanceof ProgramProjection handle ? handle : null;
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;
            private @Nullable ProgramProjection activeProjection;

            @Override
            public void validate() {
                requireCasterReady(Skills.VECTOR_ACCEL.get());
                activeProjection = initialProjection;
                if (activeProjection != null) {
                    target = activeProjection.requireEntity(player);
                } else if (entityReference instanceof Entity raw && raw.isAlive() && !raw.isRemoved()
                        && (raw.level() != level() || !actionReach.contains(raw.position()))
                        && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                        && raw.level() instanceof ServerLevel rawLevel) {
                    activeProjection = ProgramProjection.targetAny(player, rawLevel, raw.position(), raw);
                    if (activeProjection == null) throw ProgramProjection.unavailable();
                    target = raw;
                } else {
                    target = requireMovableEntity(entityReference);
                    requireEntityInRange(target);
                }
                requireFriendlyMovement(target);
                if (!isFiniteNonZero(impulse)) {
                    throw new IllegalArgumentException("Vector impulse is invalid");
                }
                if (activeProjection != null && !activeProjection.permitsMovement(
                        player, target, target.position().add(target.getDeltaMovement().add(impulse)), true)) {
                    throw ProgramProjection.unavailable();
                }
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                if (activeProjection != null) validate();
                if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                    throw new IllegalStateException("Target rejected forced movement");
                }
                charge(Skills.VECTOR_ACCEL.get(), vectorCost(strength));
                var previous = target.getDeltaMovement();
                setVelocity(target, previous.add(impulse));
                var projection = activeProjection;
                return () -> {
                    if (projection == null ? sameUsableLevel(target)
                            : target.level() == projection.level() && !target.isRemoved()) {
                        setVelocity(target, previous);
                    }
                };
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction pushVelocity(Object reference, ProgramDirection direction, double speed) {
        return () -> {
            requireCasterReady(Skills.VECTOR_ACCEL.get());
            var projection = reference instanceof ProgramProjection handle ? handle : null;
            Entity target;
            if (projection != null) {
                target = projection.requireEntity(player);
            } else if (reference instanceof Entity raw && raw.isAlive() && !raw.isRemoved()
                    && (raw.level() != level() || !actionReach.contains(raw.position()))
                    && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                    && raw.level() instanceof ServerLevel rawLevel) {
                projection = ProgramProjection.targetAny(player, rawLevel, raw.position(), raw);
                if (projection == null) throw ProgramProjection.unavailable();
                target = raw;
            } else {
                target = requireMovableEntity(reference);
                requireEntityInRange(target);
            }
            requireFriendlyMovement(target);
            if (speed == 0) return ProgramActionTransaction.Undo.NONE;
            if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                throw new IllegalArgumentException("Target rejected vector movement");
            }
            var activeProjection = projection;
            return StructureProgramActions.execute(player, Skills.VECTOR_ACCEL.get(),
                    vectorCost(AcceleratorProgramStrength.STANDARD) * costMultiplier,
                    () -> impulses.add(player, target, vector(direction).scale(Math.clamp(speed / 20, -64, 64)),
                            vectorImpulse(AcceleratorProgramStrength.MAXIMUM), activeProjection), ignored -> true);
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction pushStructure(
            ProgramStructureReference target, ProgramDirection direction, double speed) {
        return () -> {
            requireCasterReady(Skills.VECTOR_ACCEL.get());
            var body = VectorStructureService.pushBody(player, target.reference(), target.runtimeId(), actionReach.resolve().spheres())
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
        var initialProjection = entityReference instanceof ProgramProjection handle ? handle : null;
        var maximumSpeed = ProgramPowerScale.interpolate(power, 0.4, 1.2, 2.4);
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;
            private Vec3 boundedMotion;
            private @Nullable ProgramProjection activeProjection;

            @Override
            public void validate() {
                requireCasterReady(Skills.VECTOR_ACCEL.get());
                activeProjection = initialProjection;
                if (activeProjection != null) {
                    target = activeProjection.requireEntity(player);
                } else if (entityReference instanceof Entity raw && raw.isAlive() && !raw.isRemoved()
                        && (raw.level() != level() || !actionReach.contains(raw.position()))
                        && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                        && raw.level() instanceof ServerLevel rawLevel) {
                    activeProjection = ProgramProjection.targetAny(player, rawLevel, raw.position(), raw);
                    if (activeProjection == null) throw ProgramProjection.unavailable();
                    target = raw;
                } else {
                    target = requireMovableEntity(entityReference);
                    requireEntityInRange(target);
                }
                requireFriendlyMovement(target);
                if (!Double.isFinite(requested.x)
                        || !Double.isFinite(requested.y)
                        || !Double.isFinite(requested.z)) {
                    throw new IllegalArgumentException("Requested motion is invalid");
                }
                boundedMotion = requested.lengthSqr() > maximumSpeed * maximumSpeed
                        ? requested.normalize().scale(maximumSpeed)
                        : requested;
                if (activeProjection != null && !activeProjection.permitsMovement(player, target, target.position().add(boundedMotion), true))
                    throw ProgramProjection.unavailable();
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                validate();
                if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                    throw new IllegalStateException("Target rejected forced movement");
                }
                var previous = target.getDeltaMovement();
                var delta = boundedMotion.subtract(previous).length();
                charge(Skills.VECTOR_ACCEL.get(), ProgramPowerScale.cost(
                        8.0f + (float) delta * 4.0f, power));
                setVelocity(target, boundedMotion);
                var projection = activeProjection;
                return () -> {
                    if (projection == null ? sameUsableLevel(target) : target.level() == projection.level() && !target.isRemoved())
                        setVelocity(target, previous);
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
        var velocityDirection = normalized(direction);
        int level = impactLevel(strength);
        return () -> {
            var skill = Skills.KINETIC_ENERGY_APPLIED.get();
            requireCasterReady(skill);
            if (entityReference instanceof ProgramProjection projection) {
                var living = projection.requireHostileLiving(player);
                charge(skill, level * 10.0f);
                KineticEnergyApplied.Server.strikeTarget(player, living, velocityDirection, level, projection);
                return ProgramActionTransaction.Undo.NONE;
            }
            if (entityReference instanceof LivingEntity rawLiving && rawLiving.isAlive() && !rawLiving.isRemoved()
                    && (rawLiving.level() != level() || !actionReach.contains(rawLiving.position()))
                    && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                    && rawLiving.level() instanceof ServerLevel rawLevel) {
                var projection = ProgramProjection.target(player, rawLevel, rawLiving.position(), rawLiving);
                if (projection == null) throw ProgramProjection.unavailable();
                charge(skill, level * 10.0f);
                KineticEnergyApplied.Server.strikeTarget(player, rawLiving, velocityDirection, level, projection);
                return ProgramActionTransaction.Undo.NONE;
            }
            var target = requireMovableEntity(entityReference);
            if (!(target instanceof LivingEntity living)) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED, "entity");
            }
            requireEntityInRange(living);
            if (!KineticEnergyApplied.Server.canStrikeTarget(player, living)) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_PROTECTED, "entity");
            }
            charge(skill, level * 10.0f);
            KineticEnergyApplied.Server.strikeTarget(player, living, velocityDirection, level);
            return ProgramActionTransaction.Undo.NONE;
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction kineticShockwave(
            ProgramWorldPosition position,
            ProgramDirection direction,
            float power,
            boolean destroyBlocks,
            int radius
    ) {
        var normalized = normalized(direction);
        var center = new Vec3(position.x(), position.y(), position.z());
        var projection = actionReach.projection(position);
        impactBatch.add(ProgramPowerScale.cost(KineticEnergyApplied.PROGRAM_IMPACT_LEVEL * 10.0f, power) * costMultiplier);
        return new ProgramActionTransaction.ProgramAction() {
            @Override public void validate() {
                requireCasterLearned(Skills.KINETIC_ENERGY_APPLIED.get());
                if (radius < KineticEnergyApplied.MIN_PROGRAM_RADIUS || radius > KineticEnergyApplied.MAX_PROGRAM_RADIUS
                        || !ProgramPowerScale.isAccepted(power)) throw new IllegalArgumentException("Invalid shockwave");
                if (projection != null) {
                    if (!projection.validOrigin(player) || destroyBlocks && !player.mayBuild()) throw ProgramProjection.unavailable();
                } else {
                    requirePositionInRange(targets.requireSameDimensionPosition(position));
                    var block = BlockPos.containing(center);
                    if (!level().hasChunkAt(block) || !level().getWorldBorder().isWithinBounds(block))
                        throw ProgramProjection.unavailable();
                }
            }

            @Override public ProgramActionTransaction.@NonNull Undo apply() {
                validate();
                if (!impactBatch.reserve(player)) throw new ProgramActionFailure(ProgramVmDiagnostic.INSUFFICIENT_CP, null);
                if (!KineticEnergyApplied.Server.executeConfiguredProgramImpact(
                        player, center, normalized, power, destroyBlocks, radius, projection)) {
                    throw new IllegalStateException("Kinetic shockwave was rejected");
                }
                return ProgramActionTransaction.Undo.NONE;
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction redirectProjectile(
            Object projectileReference,
            ProgramDirection direction
    ) {
        var normalized = normalized(direction);
        return new ProgramActionTransaction.ProgramAction() {
            private Projectile projectile;
            private @Nullable ProgramProjection activeProjection;

            @Override
            public void validate() {
                requireCasterReady(Skills.VECTOR_REFLECTION.get());
                activeProjection = projectileReference instanceof ProgramProjection handle ? handle : null;
                Object ref;
                if (activeProjection != null) {
                    ref = activeProjection.requireHostileProjectile(player);
                } else if (projectileReference instanceof Projectile raw && raw.isAlive() && !raw.isRemoved()
                        && (raw.level() != level() || !actionReach.contains(raw.position()))
                        && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                        && raw.level() instanceof ServerLevel rawLevel) {
                    activeProjection = ProgramProjection.target(player, rawLevel, raw.position(), raw);
                    if (activeProjection == null) throw ProgramProjection.unavailable();
                    ref = raw;
                } else {
                    ref = projectileReference;
                }
                if (!(ref instanceof Projectile value)
                        || activeProjection == null && !sameUsableLevel(value)) {
                    throw new IllegalArgumentException("Projectile target is invalid");
                }
                projectile = value;
                if (activeProjection == null) requireEntityInRange(projectile);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                if (activeProjection != null && activeProjection.requireHostileProjectile(player) != projectile)
                    throw ProgramProjection.unavailable();
                var world = projectile.level();
                var previousVelocity = projectile.getDeltaMovement();
                var speed = Math.clamp(previousVelocity.length(), 0.5, 4.0);
                var previousOwner = projectile.getOwner();
                charge(Skills.VECTOR_REFLECTION.get(), 8.0f + (float) speed * 2.0f);
                projectile.setOwner(player);
                VectorProjectileStateAdapter.applyRedirect(
                        projectile, normalized.scale(speed), previousOwner);
                return () -> {
                    if (projectile.isRemoved() || projectile.level() != world) return;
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
            case ProgramFactor.Entity entity -> {
                var found = level().getEntity(entity.id());
                if (found == null && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)) {
                    for (var other : level().getServer().getAllLevels()) {
                        if (other == level()) continue;
                        found = other.getEntity(entity.id());
                        if (found != null) break;
                    }
                }
                if (found != null && found.level() instanceof ServerLevel foundLevel
                        && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)) {
                    var dest = found.position().add(vector(direction).scale(displacementRange(strength)));
                    if (foundLevel != level() || !actionReach.contains(found.position()) || !actionReach.contains(dest)) {
                        var handle = ProgramProjection.targetAny(player, foundLevel, found.position(), found);
                        if (handle == null) throw ProgramProjection.unavailable();
                        yield displaceEntity(handle, direction, strength);
                    }
                }
                yield displaceEntity(entity, direction, strength);
            }
            case ProgramFactor.Vector block -> {
                var address = block.value().position(level().dimension().identifier());
                var proj = actionReach.projection(address);
                if (proj == null && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)) {
                    var srcPos = BlockPos.containing(block.value().x(), block.value().y(), block.value().z());
                    var dstPos = blockDisplacementDestination(srcPos, direction, blockDisplacementRange(strength));
                    if (!actionReach.contains(Vec3.atCenterOf(dstPos))) {
                        proj = ProgramProjection.requirePoint(player, address);
                    }
                }
                yield displaceBlock(block.value(), direction, strength, proj);
            }
            case ProgramFactor.Empty ignored -> throw new ProgramActionFailure(ProgramVmDiagnostic.NO_SIGHT_TARGET, null);
            default -> throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED, null);
        };
    }

    ProgramActionTransaction.ProgramAction displaceEntity(
            Object entityReference,
            ProgramDirection direction,
            AcceleratorProgramStrength strength
    ) {
        var initialProjection = entityReference instanceof ProgramProjection handle ? handle : null;
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;
            private Vec3 targetPosition;
            private @Nullable ProgramProjection activeProjection;

            @Override
            public void validate() {
                requireCasterReady(Skills.VECTOR_ACCEL.get());
                activeProjection = initialProjection;
                if (activeProjection == null) {
                    target = requireMovableEntity(level().getEntity(((ProgramFactor.Entity) entityReference).id()));
                    requireEntityInRange(target);
                } else {
                    target = activeProjection.requireEntity(player);
                }
                requireFriendlyMovement(target);
                if (target.isPassenger() || target.isVehicle()) {
                    throw new IllegalArgumentException("Mounted entity displacement is not supported");
                }
                targetPosition = target.position().add(vector(direction).scale(displacementRange(strength)));
                if (activeProjection == null && !actionReach.contains(targetPosition)
                        && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                        && target.level() instanceof ServerLevel targetLevel) {
                    activeProjection = ProgramProjection.targetAny(player, targetLevel, target.position(), target);
                    if (activeProjection == null) throw ProgramProjection.unavailable();
                }
                if (activeProjection == null) {
                    requirePositionInRange(targetPosition);
                    requireEntityMovementDestination(target, targetPosition);
                } else if (!activeProjection.permitsMovement(player, target, targetPosition, true)) {
                    throw ProgramProjection.unavailable();
                }
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                if (activeProjection != null) validate();
                if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                    throw new IllegalStateException("Target rejected forced movement");
                }
                charge(Skills.VECTOR_ACCEL.get(), displacementCost(strength));
                var movement = AcceleratorEntityMovementRuntime.start(
                        player, target, targetPosition, entityMovementSpeed(strength), activeProjection);
                return movement::rollback;
            }
        };
    }

    ProgramActionTransaction.ProgramAction displaceBlock(
            ProgramVector block,
            ProgramDirection direction,
            AcceleratorProgramStrength strength, @Nullable ProgramProjection projection
    ) {
        var world = projection == null ? level() : projection.level();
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

                sourcePos = projection == null ? BlockPos.containing(block.x(), block.y(), block.z()) : projection.requireBlock(player);
                destinationPos = blockDisplacementDestination(sourcePos, direction, blockDisplacementRange(strength));
                if (projection == null) {
                    requireBlockInRange(sourcePos);
                    requireBlockInRange(destinationPos);
                } else if (!ProgramProjection.loadedArea(world, new AABB(sourcePos).minmax(new AABB(destinationPos)).inflate(1))) {
                    throw ProgramProjection.unavailable();
                }
                requireEditableBlock(world, sourcePos);
                requireEditableBlock(world, destinationPos);
                sourceState = world.getBlockState(sourcePos);
                if (sourceState.isAir()) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_SOURCE_AIR, "target", null);
                }
                if (sourceState.hasBlockEntity()
                        || sourceState.getDestroySpeed(world, sourcePos) < 0.0f
                        || sourceState.is(Blocks.MOVING_PISTON)) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_SOURCE_IMMOVABLE, "target", null);
                }
                if (!world.getBlockState(destinationPos).isAir()) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_OCCUPIED, "direction", null);
                }
                if (!sourceState.canSurvive(world, destinationPos)) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_UNSUPPORTED, "direction", null);
                }
                if (!world.getEntities(null, new AABB(destinationPos)).isEmpty()) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_ENTITY, "direction", null);
                }
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                if (projection != null) projection.requireBlock(player);
                if (!world.hasChunkAt(sourcePos) || !world.hasChunkAt(destinationPos)
                        || !world.getBlockState(sourcePos).equals(sourceState)
                        || !world.getBlockState(destinationPos).isAir()) {
                    throw new IllegalStateException("Block displacement target changed before execution");
                }
                charge(Skills.KINETIC_ENERGY_APPLIED.get(), blockDisplacementCost(strength));
                var movement = AcceleratorBlockDisplacementRuntime.start(
                        player,
                        sourcePos,
                        destinationPos,
                        sourceState,
                        blockMovementSpeed(strength), projection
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
    public @NonNull ProgramStructureOperationResult finishStructureMovement(@NonNull ProgramStructureControl control) {
        var status = structureControlStatus(control);
        if (status.status() != ProgramStructureOperationResult.Status.COMPLETED) return status;
        if (SubLevelStructureRefs.isSubLevel(control.reference())) return subLevelControls.stopMovement(control);
        return operationResult(VectorStructureService.programStopMove(player, control.reference(), control.controlId()));
    }

    @Override
    public @NonNull ProgramStructureOperationResult structureControlStatus(@NonNull ProgramStructureControl control) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        var rejection = validateControl(control);
        return rejection == null ? org.academy.internal.common.ability.program.ProgramStructureControlChecks.inspect(player, control, actionReach)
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
    public @NonNull Operation rotateOrientation(@NonNull ProgramStructureControl control, @Nullable ProgramStructurePose pose) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        return orientationControls.rotate(control, pose, Skills.KINETIC_THROW.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation resetOrientation(@NonNull ProgramStructureControl control, @NonNull ResetRequest request) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        return orientationControls.reset(control, request, Skills.KINETIC_THROW.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation spinStructure(@NonNull ProgramStructureControl control, @NonNull SpinRequest request) {
        requireCasterReady(Skills.KINETIC_THROW.get());
        return orientationControls.spin(control, request, Skills.KINETIC_THROW.get(), STRUCTURE_MOVE_COST * costMultiplier);
    }

    @Override
    public @NonNull Operation orientationStatus(@NonNull ProgramStructureControl control, @NonNull UUID operationId) {
        requireCasterReady(Skills.KINETIC_THROW.get());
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

    private void requireBlockInRange(BlockPos position) {
        if (!actionReach.contains(Vec3.atCenterOf(position))) {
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

    private void requireEditableBlock(ServerLevel world, BlockPos position) {
        if (!world.isInWorldBounds(position) || !world.hasChunkAt(position)
                || !world.getWorldBorder().isWithinBounds(position)
                || !world.mayInteract(player, position) || player.blockActionRestricted(world, position, player.gameMode.getGameModeForPlayer())) {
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
        return targets.requireLocalPosition(position);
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
        var center = targets.requireSameDimensionPosition(new ProgramWorldPosition(
                block.dimension(), block.x() + 0.5, block.y() + 0.5, block.z() + 0.5));
        if (!actionReach.permitsPoint(level(), center)) {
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
            point = targets.requireSameDimensionPosition(target);
        }
        if (point == null) return null;
        if (anchorWorld != null && target != null) {
            var state = StructureDynamics.motion(level(), control.reference()).orElse(null);
            if (state == null) return null;
            var center = state.pose().localToWorldPoint(state.localCenterOfMass());
            point = point.add(center.subtract(anchorWorld));
        }
        if (!actionReach.permitsPoint(level(), point)) return null;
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

        private void add(float cost) {
            costs.add(cost);
        }

        private boolean reserve(ServerPlayer player) {
            if (costs.isEmpty()) return true;
            if (!KineticEnergyApplied.Server.tryReserveProgramImpactCosts(player, costs)) return false;
            costs.clear();
            return true;
        }
    }

}
