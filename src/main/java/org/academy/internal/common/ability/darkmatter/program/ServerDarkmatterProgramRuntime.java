package org.academy.internal.common.ability.darkmatter.program;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterLiquid;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.darkmatter.DarkmatterBlocks;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.resource.DarkmatterPhase;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterDisassemble;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterCut;
import org.academy.internal.common.ability.darkmatter.skills.lv3.DarkmatterRadiation;
import org.academy.internal.common.ability.darkmatter.skills.lv4.DarkmatterCreation;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramActionFailure;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/**
 * Authoritative Minecraft-server adapter for Darkmatter programs.
 */
public final class ServerDarkmatterProgramRuntime implements DarkmatterProgramRuntime, ForwardingProgramTargetResolver {
    public static final double MAX_QUERY_RANGE = AbilityProgramSpatialRanges.forCategory(
            DarkmatterProgramNodeCatalog.DARKMATTER).queryRange();
    public static final double MAX_ACTION_RANGE = AbilityProgramSpatialRanges.forCategory(
            DarkmatterProgramNodeCatalog.DARKMATTER).actionRange();
    public static final int MAX_QUERY_RESULTS = ProgramFactor.Collection.MAX_MEMBERS;

    private final ServerPlayer player;
    private final float costMultiplier;
    private final ServerProgramTargetResolver targets;
    private final ProgramReach actionReach;
    private final DarkmatterBlocks.@Nullable Event blockEvent;
    @Override
    public @NonNull ProgramTargetResolver targetResolver() {
        return targets;
    }

    public ServerDarkmatterProgramRuntime(ServerPlayer player) {
        this(player, 1.0f);
    }

    public ServerDarkmatterProgramRuntime(ServerPlayer player, float costMultiplier) {
        this(player, costMultiplier, null);
    }

    public ServerDarkmatterProgramRuntime(ServerPlayer player, float costMultiplier,
                                         DarkmatterBlocks.@Nullable Event blockEvent) {
        this.player = Objects.requireNonNull(player, "player");
        this.costMultiplier = requireCostMultiplier(costMultiplier);
        this.blockEvent = blockEvent;
        targets = new ServerProgramTargetResolver(player, DarkmatterProgramNodeCatalog.DARKMATTER, MAX_QUERY_RESULTS);
        actionReach = ProgramReach.action(player, DarkmatterProgramNodeCatalog.DARKMATTER);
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
    public PhaseState phaseState() {
        var phase = DarkmatterPhase.snapshot(player);
        var matter = AbilitySystemServer.getSystem(player)
                .getDarkmatterResourceManager().getView(player);
        return new PhaseState(
                phase.alphaPower(),
                phase.betaPower(),
                phase.activeGammaPower(),
                matter.totalMatter(),
                matter.effectiveCapacity()
        );
    }

    @Override
    public @NonNull Optional<ProgramBlockPosition> lookBlockTarget() {
        return targets.lookBlockTarget();
    }

    @Override
    public ProgramActionTransaction.ProgramAction constructBlock(ProgramBlockPosition position,
            DarkmatterBlockProfile profile) {
        return constructBlock(position, profile, Direction.UP);
    }

    @Override
    public ProgramActionTransaction.ProgramAction constructBlock(ProgramBlockPosition position,
            DarkmatterBlockProfile profile, Direction face) {
        var projection = actionReach.projection(position.center());
        return () -> {
            requireCasterReady(Skills.DARKMATTER_SHAPING.get());
            var target = checkedBlock(position, projection);
            if (!DarkmatterShaping.Server.constructBlock(projection == null ? targets.level() : projection.level(),
                    player, target, profile, costMultiplier, face)) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "position", null);
            }
            return ProgramActionTransaction.Undo.NONE;
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction constructLiquid(ProgramBlockPosition position, DarkmatterLiquid liquid) {
        var projection = actionReach.projection(position.center());
        return () -> {
            requireCasterReady(Skills.DARKMATTER_SHAPING.get());
            var target = checkedBlock(position, projection);
            var result = DarkmatterShaping.Server.constructLiquid(projection == null ? targets.level() : projection.level(),
                    player, target, liquid, costMultiplier);
            if (result != DarkmatterBlocks.LiquidPlacement.PLACED) {
                var diagnostic = switch (result) {
                    case PROTECTED -> ProgramVmDiagnostic.TARGET_PROTECTED;
                    case OCCUPIED -> ProgramVmDiagnostic.DARKMATTER_LIQUID_OCCUPIED;
                    case EVAPORATES -> ProgramVmDiagnostic.DARKMATTER_LIQUID_EVAPORATES;
                    case INSUFFICIENT_MATTER -> ProgramVmDiagnostic.DARKMATTER_LIQUID_INSUFFICIENT_MP;
                    default -> ProgramVmDiagnostic.ACTION_TARGET_UNREACHABLE;
                };
                throw new ProgramActionFailure(diagnostic, null);
            }
            return ProgramActionTransaction.Undo.NONE;
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction disassemble(
            ProgramFactor.Collection members, float power
    ) {
        return disassemble(members, power, phase -> { throw ProgramProjection.unavailable(); });
    }

    ProgramActionTransaction.ProgramAction disassemble(ProgramFactor.Collection members, float power,
            Function<ProgramFactor.Projection, ProgramProjection> resolve) {
        var actions = new ArrayList<ProgramActionTransaction.ProgramAction>();
        var positions = new HashSet<ProgramBlockPosition>();
        var entities = new HashSet<UUID>();
        var level = player.level();
        for (var member : members.values()) {
            var handle = member instanceof ProgramFactor.Projection phase ? resolve.apply(phase) : null;
            if (member instanceof ProgramFactor.Entity || member instanceof ProgramFactor.Projection phase && phase.entity().isPresent()) {
                Entity subject;
                if (handle != null) {
                    subject = handle.requireHostileLiving(player);
                } else {
                    var id = ((ProgramFactor.Entity) member).id();
                    subject = level.getEntity(id);
                    if (subject == null && ProgramSpacePolicy.canProject(player)) {
                        for (var other : level.getServer().getAllLevels()) {
                            if (other == level) continue;
                            subject = other.getEntity(id);
                            if (subject != null) break;
                        }
                    }
                }
                if (!(subject instanceof LivingEntity living) || !living.isAlive() || !entities.add(living.getUUID())) continue;
                if (handle == null && (living.level() != level || !actionReach.contains(living.position()))) {
                    handle = living.level() instanceof ServerLevel targetLevel
                            ? ProgramProjection.target(player, targetLevel, living.position(), living) : null;
                    if (handle == null) throw ProgramProjection.unavailable();
                }
                actions.add(disassembleEntity(living, power, handle));
            } else if (member instanceof ProgramFactor.Vector || handle != null) {
                var block = ProgramBlockPosition.containing(member instanceof ProgramFactor.Vector(var vector)
                        ? vector.position(level.dimension().identifier()) : ((ProgramFactor.Projection) member).address());
                if (!positions.add(block)) continue;
                if (handle == null) handle = actionReach.projection(block.center());
                var pos = checkedBlock(block, handle);
                var world = handle == null ? level : handle.level();
                if (!world.getBlockState(pos).isAir()) actions.add(disassembleBlock(block, power, handle));
            }
        }
        return () -> {
            requireCasterReady(Skills.DARKMATTER_DISASSEMBLE.get());
            if (actions.isEmpty()) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.DARKMATTER_NO_DISASSEMBLY_TARGET, "targets", null);
            }
            for (var action : actions) action.validate();
            for (var action : actions) action.apply();
            return ProgramActionTransaction.Undo.NONE;
        };
    }

    private ProgramActionTransaction.ProgramAction disassembleBlock(
            ProgramBlockPosition block,
            float power, @Nullable ProgramProjection projection
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private BlockPos target;

            @Override
            public void validate() {
                requireCasterReady(Skills.DARKMATTER_DISASSEMBLE.get());
                target = checkedBlock(block, projection);
                requireDisassembleBlock(target, projection);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                requireCasterReady(Skills.DARKMATTER_DISASSEMBLE.get());
                target = checkedBlock(block, projection);
                if (!DarkmatterDisassemble.Server.tryProgramDestroyBlock(
                        player,
                        target,
                        actionReach::contains,
                        disassembleCost(power) * costMultiplier, projection
                )) {
                    throw new IllegalStateException(
                            "Darkmatter block disassembly was rejected");
                }
                return ProgramActionTransaction.Undo.NONE;
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction darkmatterInterference(ProgramDirection direction, int ticks) {
        return () -> {
            requireCasterReady(Skills.DARKMATTER_RADIATION.get());
            var close = DarkmatterRadiation.Server.startDirected(player,
                    new Vec3(direction.x(), direction.y(), direction.z()), ticks);
            if (close == null) throw new IllegalStateException("Darkmatter interference was rejected");
            return close::run;
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction darkmatterCut(
            ProgramDirection direction,
            float power
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private Vec3 normalizedDirection;

            @Override
            public void validate() {
                requireCasterReady(Skills.DARKMATTER_CUT.get());
                normalizedDirection = requireHorizontalDirection(direction);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                requireCasterReady(Skills.DARKMATTER_CUT.get());
                normalizedDirection = requireHorizontalDirection(direction);
                if (!DarkmatterCut.Server.tryProgramCast(
                        player,
                        normalizedDirection,
                        cutRadius(power),
                        cutDamageScale(power),
                        cutCost(power) * costMultiplier
                )) {
                    throw new IllegalStateException("Darkmatter Cut program cast was rejected");
                }
                return ProgramActionTransaction.Undo.NONE;
            }
        };
    }

    private ProgramActionTransaction.ProgramAction disassembleEntity(
            Object entity,
            float power, @Nullable ProgramProjection projection
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private LivingEntity target;

            @Override
            public void validate() {
                requireCasterReady(Skills.DARKMATTER_DISASSEMBLE.get());
                target = requireDisassembleTarget(entity, projection);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                requireCasterReady(Skills.DARKMATTER_DISASSEMBLE.get());
                target = requireDisassembleTarget(entity, projection);
                if (!DarkmatterDisassemble.Server.tryProgramAttack(
                        player,
                        target,
                        actionReach::contains,
                        disassembleDamageScale(power),
                        disassembleCost(power) * costMultiplier, projection
                )) {
                    throw new IllegalStateException(
                            "Darkmatter entity disassembly was rejected");
                }
                return ProgramActionTransaction.Undo.NONE;
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction createBeetle(
            ProgramWorldPosition position,
            float power
    ) {
        var handle = actionReach.projection(position);
        var level = handle == null ? player.level() : handle.level();
        var point = handle == null ? beetlePosition(position) : handle.origin();
        if (blockEvent != null && !blockEvent.dimension().equals(level.dimension().identifier())) throw ProgramProjection.unavailable();
        requireInBlockRange(point);
        Predicate<Vec3> reachable = handle == null ? actionReach::contains
                : pos -> handle.validOrigin(player) && ProgramProjection.loadedArea(level,
                new AABB(pos, pos).inflate(2));
        return new ProgramActionTransaction.ProgramAction() {
            @Override
            public void validate() {
                requireCasterReady(Skills.DARKMATTER_CREATION.get());
                var failure = DarkmatterCreation.Server.programCreationFailure(
                        level, player, point, reachable, true);
                if (failure != null) throw beetleFailure(failure);
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                requireCasterReady(Skills.DARKMATTER_CREATION.get());
                var result = DarkmatterCreation.Server.tryProgramCreateDetailed(
                        level, player, point, reachable);
                var created = result.entity();
                if (created == null) throw beetleFailure(result.outcome());
                return () -> DarkmatterCreation.Server.discardProgramCreated(player, created);
            }
        };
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

    private BlockPos checkedBlock(ProgramBlockPosition block, @Nullable ProgramProjection projection) {
        if (projection != null) {
            var pos = projection.requireBlock(player);
            if (blockEvent != null && !projection.level().dimension().identifier().equals(blockEvent.dimension())
                    || !ProgramProjection.loadedArea(projection.level(), new AABB(pos).inflate(1)))
                throw ProgramProjection.unavailable();
            requireInBlockRange(Vec3.atCenterOf(pos));
            return pos;
        }
        Objects.requireNonNull(block, "block");
        if (!block.dimension().equals(player.level().dimension().identifier())) {
            throw new IllegalArgumentException("Block is in another dimension");
        }
        var position = new BlockPos(block.x(), block.y(), block.z());
        if (!hasChunkAt(player.level(), position) || !actionReach.contains(Vec3.atCenterOf(position)))
            throw ProgramProjection.unavailable();
        requireInBlockRange(Vec3.atCenterOf(position));
        return position;
    }

    private LivingEntity requireDisassembleTarget(
            Object value,
            @Nullable ProgramProjection projection
    ) {
        if (!(value instanceof LivingEntity target)
                || projection == null && !targets.sameUsableLevel(target)
                || blockEvent != null && !blockEvent.contains(target)
                || !DarkmatterDisassemble.Server.canProgramAttack(
                player, target, actionReach::contains, projection)) {
            throw new IllegalArgumentException(
                    "Entity cannot be disassembled by this program");
        }
        return target;
    }

    private void requireInBlockRange(Vec3 position) {
        if (blockEvent != null && (!player.level().dimension().identifier().equals(blockEvent.dimension())
                || !blockEvent.position().closerToCenterThan(position, blockEvent.range()))) {
            throw new IllegalArgumentException("Target is outside the darkmatter block influence range");
        }
    }

    private void requireDisassembleBlock(BlockPos target, @Nullable ProgramProjection projection) {
        switch (DarkmatterDisassemble.Server.programBlockDestroyStatus(
                player, target, actionReach::contains, projection)) {
            case ALLOWED -> {
            }
            case INVALID_TARGET -> throw new IllegalArgumentException(
                    "Darkmatter block target is invalid");
            case OUT_OF_RANGE -> throw new IllegalArgumentException(
                    "Darkmatter block target is outside program range");
            case DESTRUCTION_DISABLED -> throw new IllegalStateException(
                    "Darkmatter block destruction is disabled");
            case UNBREAKABLE_OR_PROTECTED -> throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_PROTECTED, "targets", null);
        }
    }

    private void requireCasterReady(Skill skill) {
        if (!player.isAlive()
                || player.hasDisconnected()
                || player.isSpectator()
                || !skill.isEnabled(player)) {
            throw new IllegalStateException("Required Darkmatter skill is unavailable");
        }
    }

    private static float requireCostMultiplier(float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier <= 0.0f) {
            throw new IllegalArgumentException("Program cost multiplier must be positive");
        }
        return multiplier;
    }

    private static Vec3 requireHorizontalDirection(ProgramDirection direction) {
        Objects.requireNonNull(direction, "direction");
        var horizontal = new Vec3(direction.x(), 0.0, direction.z());
        if (horizontal.lengthSqr() < 1.0E-8) {
            throw new IllegalArgumentException(
                    "Darkmatter Cut requires a non-vertical direction");
        }
        return horizontal.normalize();
    }

    private static float disassembleCost(float power) {
        return ProgramPowerScale.cost(10.0f, power);
    }

    private static float disassembleDamageScale(float power) {
        return ProgramPowerScale.damageMultiplier(power);
    }

    private static double cutRadius(float power) {
        ProgramPowerScale.require(power);
        return 10.0;
    }

    private static float cutDamageScale(float power) {
        return ProgramPowerScale.damageMultiplier(power);
    }

    private static float cutCost(float power) {
        return ProgramPowerScale.cost(20.0f, power);
    }

    private Vec3 beetlePosition(ProgramWorldPosition position) {
        try {
            var spawn = targets.requireSameDimensionPosition(position);
            requireInBlockRange(spawn);
            return spawn;
        } catch (IllegalArgumentException invalidPosition) {
            throw beetleFailure(DarkmatterCreation.SummonResult.NO_SPAWN_SPACE);
        }
    }

    private static ProgramActionFailure beetleFailure(DarkmatterCreation.SummonResult result) {
        return switch (result) {
            case LIMIT_REACHED -> new ProgramActionFailure(ProgramVmDiagnostic.DARKMATTER_BEETLE_LIMIT, null);
            case INSUFFICIENT_MP -> new ProgramActionFailure(ProgramVmDiagnostic.DARKMATTER_BEETLE_MATTER, null);
            case INSUFFICIENT_CP -> new ProgramActionFailure(ProgramVmDiagnostic.DARKMATTER_BEETLE_CP, null);
            case NO_SPAWN_SPACE -> new ProgramActionFailure(ProgramVmDiagnostic.DARKMATTER_BEETLE_POSITION, "position", null);
            case UNAVAILABLE -> new ProgramActionFailure(ProgramVmDiagnostic.SKILL_UNAVAILABLE, null);
            default -> new ProgramActionFailure(ProgramVmDiagnostic.ACTION_REJECTED, null);
        };
    }
}
