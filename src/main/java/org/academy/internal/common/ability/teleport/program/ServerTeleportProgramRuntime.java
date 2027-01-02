package org.academy.internal.common.ability.teleport.program;

import java.util.Optional;
import java.util.Objects;
import java.util.List;
import java.util.Comparator;
import java.util.ArrayList;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramActionFailure;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramVector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureTeleports;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.BlockItemDropCapture;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.server.ability.spatial.SpatialTransferProtection;
import org.academy.api.server.ability.teleport.SpatialInterference;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.academy.internal.common.ability.program.*;
import org.academy.internal.common.ability.teleport.effect.NeedleDamage;
import org.academy.internal.common.ability.teleport.targeting.TeleportSafety;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.api.server.ability.AbilityBlockDrops;
import org.academy.api.server.ability.AbilitySystemServer;
import org.joml.Quaterniond;
import org.jspecify.annotations.Nullable;

import java.util.*;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

public final class ServerTeleportProgramRuntime implements TeleportProgramRuntime, ForwardingProgramTargetResolver {
    public static final double MAX_QUERY_RANGE = AbilityProgramSpatialRanges.forCategory(
            TeleportProgramNodeCatalog.TELEPORT).queryRange();
    public static final double MAX_ACTION_RANGE = AbilityProgramSpatialRanges.forCategory(
            TeleportProgramNodeCatalog.TELEPORT).actionRange();
    public static final int MAX_QUERY_RESULTS = ProgramFactor.Collection.MAX_MEMBERS;
    private static final double BLOCK_CELL_CONTACT_EPSILON = 1.0e-7;
    private static final float BLOCK_ITEM_BASE_CP_COST = 5.0f;
    private static final float BLOCK_ITEM_MAX_EXTRA_CP = 20.0f;
    private static final float BLOCK_ITEM_MAX_HARDNESS_DAMAGE = 1000.0f;
    private static final float BLOCK_ITEM_DAMAGE_CP_RATIO = 0.1f;
    private static final float BLOCK_ITEM_HARDNESS_DAMAGE_MULTIPLIER = 10.0f;
    private static final float BLOCK_ITEM_MAX_HEALTH_DAMAGE_RATIO = 0.05f;

    private final ServerPlayer player;
    private final float costMultiplier;
    private final ServerProgramTargetResolver targets;
    private final ProgramReach actionReach;

    public ServerTeleportProgramRuntime(ServerPlayer player) {
        this(player, 1.0f);
    }

    public ServerTeleportProgramRuntime(ServerPlayer player, float costMultiplier) {
        this.player = Objects.requireNonNull(player, "player");
        this.costMultiplier = requireCostMultiplier(costMultiplier);
        targets = new ServerProgramTargetResolver(player, TeleportProgramNodeCatalog.TELEPORT, MAX_QUERY_RESULTS);
        actionReach = ProgramReach.action(player, TeleportProgramNodeCatalog.TELEPORT);
    }

    private static float requireCostMultiplier(float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier <= 0.0f) {
            throw new IllegalArgumentException("Program cost multiplier must be positive");
        }
        return multiplier;
    }

    private static void restore(
            Entity entity,
            ServerLevel level,
            Vec3 position,
            Vec3 motion,
            float yaw,
            float pitch
    ) {
        if (!(entity.level() instanceof ServerLevel)
                || entity.isRemoved()) {
            return;
        }
        EntityMotionGuard.runInternalCorrection(entity, () -> {
            var restored = TeleportSync.teleportInstantlyAndResolve(entity, level, position, yaw, pitch);
            if (restored == null) {
                throw new IllegalStateException("Unable to restore teleported entity");
            }
            restored.setDeltaMovement(motion);
            restored.hurtMarked = true;
            syncMotion(restored);
        });
    }

    private static void syncMotion(Entity entity) {
        if (entity instanceof ServerPlayer targetPlayer && targetPlayer.connection != null) {
            targetPlayer.connection.send(new ClientboundSetEntityMotionPacket(targetPlayer));
        }
    }

    static boolean touchesBlockCell(AABB entityBounds, AABB cell) {
        return entityBounds.maxX >= cell.minX && entityBounds.minX <= cell.maxX
                && entityBounds.maxY >= cell.minY && entityBounds.minY <= cell.maxY
                && entityBounds.maxZ >= cell.minZ && entityBounds.minZ <= cell.maxZ;
    }

    static float blockItemBaseDamage(float rawDamage) {
        if (!Float.isFinite(rawDamage)) return 0.0f;
        return Math.clamp(rawDamage, 0.0f, BLOCK_ITEM_MAX_HARDNESS_DAMAGE);
    }

    static float blockItemBaseDamage(
            float rawDamage,
            float targetMaxHealth
    ) {
        if (!Float.isFinite(targetMaxHealth)) return 0.0f;
        var hardnessDamage = blockItemBaseDamage(rawDamage);
        var maxHealthDamage = Math.max(0.0f, targetMaxHealth)
                * BLOCK_ITEM_MAX_HEALTH_DAMAGE_RATIO;
        return Math.max(hardnessDamage, maxHealthDamage);
    }

    static float blockItemHardnessDamage(float hardness) {
        if (!Float.isFinite(hardness) || !(hardness > 0.0f)) return 0.0f;
        return Math.min(hardness, BLOCK_ITEM_MAX_HARDNESS_DAMAGE / BLOCK_ITEM_HARDNESS_DAMAGE_MULTIPLIER)
                * BLOCK_ITEM_HARDNESS_DAMAGE_MULTIPLIER;
    }

    static float blockItemTeleportCost(float rawDamage) {
        return BLOCK_ITEM_BASE_CP_COST
                + Math.min(BLOCK_ITEM_MAX_EXTRA_CP, blockItemBaseDamage(rawDamage) * BLOCK_ITEM_DAMAGE_CP_RATIO);
    }

    private static BlockState orient(
            BlockState state,
            @Nullable ProgramDirection direction
    ) {
        if (direction == null) return state;
        var facing = nearestDirection(direction);
        if (state.hasProperty(BlockStateProperties.FACING)) {
            return state.setValue(BlockStateProperties.FACING, facing);
        }
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            if (facing.getAxis().isVertical()) {
                facing = Math.abs(direction.x()) >= Math.abs(direction.z())
                        ? direction.x() >= 0.0 ? Direction.EAST : Direction.WEST
                        : direction.z() >= 0.0 ? Direction.SOUTH : Direction.NORTH;
            }
            return state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        }
        return state;
    }

    private static Direction nearestDirection(ProgramDirection direction) {
        var x = direction.x();
        var y = direction.y();
        var z = direction.z();
        if (Math.abs(y) >= Math.abs(x) && Math.abs(y) >= Math.abs(z)) {
            return y >= 0.0 ? Direction.UP : Direction.DOWN;
        }
        return Math.abs(x) >= Math.abs(z)
                ? x >= 0.0 ? Direction.EAST : Direction.WEST
                : z >= 0.0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static void restoreBlockEntity(ServerLevel level, BlockPos position, BlockState state, @Nullable CompoundTag tag) {
        if (tag == null) return;
        var blockEntity = BlockEntity.loadStatic(
                position.immutable(), state, tag, level.registryAccess());
        if (blockEntity != null) {
            level.setBlockEntity(blockEntity);
            blockEntity.setChanged();
        }
    }

    static float rotationYaw(ProgramDirection direction) {
        return (float) Math.toDegrees(Math.atan2(-direction.x(), direction.z()));
    }

    static float rotationPitch(ProgramDirection direction) {
        return (float) Math.toDegrees(-Math.asin(Math.clamp(direction.y(), -1.0, 1.0)));
    }

    private static float selfCost(float power) {
        return ProgramPowerScale.cost(10.0f, power);
    }

    static double entityTargetRange(float power) {
        ProgramPowerScale.require(power);
        return MAX_ACTION_RANGE;
    }

    static double entityMoveRange(float power) {
        ProgramPowerScale.require(power);
        return MAX_ACTION_RANGE;
    }

    private static float entityBaseCost(float power) {
        return ProgramPowerScale.cost(30.0f, power);
    }

    static float entityCost(float power, double actualDistance) {
        return distanceAdjustedCost(entityBaseCost(power), actualDistance);
    }

    public static float entityCostForTest(float power, double actualDistance) {
        return entityCost(power, actualDistance);
    }

    private static float distanceAdjustedCost(float baseCost, double actualDistance) {
        if (!Double.isFinite(actualDistance) || actualDistance < 0.0) {
            throw new IllegalArgumentException("Teleport distance must be finite and non-negative");
        }
        double billedDistance = Math.min(64.0, actualDistance);
        if (billedDistance <= 16.0) return baseCost * 0.25f;
        if (billedDistance <= 32.0) return baseCost * 0.5f;
        return baseCost;
    }

    @Override
    public ProgramTargetResolver targetResolver() {
        return targets;
    }

    @Override
    public Object caster() {
        return targets.caster();
    }

    @Override
    public Optional<Object> lookTarget() {
        return targets.lookTarget();
    }

    @Override
    public Optional<ProgramBlockPosition> lookBlockTarget() {
        return targets.lookBlockTarget();
    }

    @Override
    public ProgramActionTransaction.ProgramAction teleportSelf(
            ProgramWorldPosition destination,
            float power
    ) {
        return teleportAction(
                player,
                destination,
                power,
                Skills.SELF_TELEPORT.get(),
                Double.POSITIVE_INFINITY,
                selfCost(power),
                false,
                false,
                false,
                true,
                null
        );
    }

    @Override
    public ProgramActionTransaction.ProgramAction teleportEntity(
            Object targetReference,
            Object destinationReference,
            @Nullable ProgramDirection direction,
            float power,
            TeleportProgramNodeCatalog.TargetType targetType
    ) {
        if (targetType == TeleportProgramNodeCatalog.TargetType.BLOCK) {
            return teleportBlockAction(targetReference, destinationReference, direction, power);
        }
        if (targetType == TeleportProgramNodeCatalog.TargetType.STRUCTURE) {
            return teleportStructureAction(targetReference, destinationReference, direction, power);
        }
        if (targetReference instanceof ProgramProjection || destinationReference instanceof ProgramProjection
                || targetReference instanceof Entity entity && needsProjection(entity, destinationPosition(destinationReference))) {
            var destination = destinationReference instanceof ProgramProjection handle && !handle.isEntityProjection()
                    ? handle
                    : ProgramProjection.requirePoint(player, destinationPosition(destinationReference));
            return teleportProjected(targetReference, destination, direction, power);
        }
        return new ProgramActionTransaction.ProgramAction() {
            private ProgramActionTransaction.@Nullable ProgramAction action;

            @Override
            public void validate() throws Exception {
                var target = requireEntityTarget(targetReference);
                requireEntityInRange(target);
                if (target != player) requireMovementAllowed(target);
                action = teleportAction(
                        target,
                        destinationPosition(destinationReference),
                        power,
                        Skills.QUICK_LOCATION_TELEPORT.get(),
                        actionReach.resolve().maximumRadius(),
                        entityBaseCost(power),
                        true,
                        target != player,
                        true,
                        false,
                        direction
                );
                action.validate();
            }

            @Override
            public ProgramActionTransaction.Undo apply() throws Exception {
                if (action == null) {
                    throw new IllegalStateException("Entity Teleport was not validated");
                }
                return action.apply();
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction teleportRelative(Object target, ProgramVector offset,
                                                                   int dimensions, TeleportProgramNodeCatalog.TargetType type) {
        return teleportRelative(target, offset, dimensions, type, TeleportProgramNodeCatalog.RelativeMode.CASTER);
    }

    @Override
    public ProgramActionTransaction.ProgramAction teleportRelative(Object target, ProgramVector offset,
                                                                   int dimensions, TeleportProgramNodeCatalog.TargetType type, TeleportProgramNodeCatalog.RelativeMode mode) {
        var point = switch (mode) {
            case CASTER -> casterRelativePoint(offset);
            case TARGET -> {
                var base = targetOrigin(target, type);
                yield new ProgramWorldPosition(base.dimension(), base.x() + offset.x(),
                        base.y() + offset.y(), base.z() + offset.z());
            }
        };
        var origin = point.dimension();
        var destinationDimension = origin;
        if (dimensions != 0) {
            if (type != TeleportProgramNodeCatalog.TargetType.ENTITY) {
                throw new IllegalArgumentException("Dimension offsets require an entity target");
            }
            var dimensionsByName = player.level().getServer().levelKeys().stream()
                    .map(ResourceKey::identifier)
                    .sorted(Comparator.comparing(Identifier::toString))
                    .toList();
            var index = dimensionsByName.indexOf(origin);
            if (index < 0) throw new IllegalArgumentException("Teleport origin dimension is unavailable");
            destinationDimension = dimensionsByName.get(Math.floorMod((long) index + dimensions, dimensionsByName.size()));
        }
        var destination = new ProgramWorldPosition(destinationDimension, point.x(), point.y(), point.z());

        if (destinationDimension.equals(origin) || target instanceof ProgramProjection
                || ProgramSpacePolicy.canProject(player))
            return teleportEntity(target, destination, null, 1, type);
        var entity = requireEntityTarget(target);
        requireEntityInRange(entity);
        if (entity != player) requireMovementAllowed(entity);
        return teleportAction(entity, destination, 1, Skills.QUICK_LOCATION_TELEPORT.get(), Double.POSITIVE_INFINITY,
                entityBaseCost(1), true, entity != player, false, true, null);
    }

    private ProgramWorldPosition casterRelativePoint(ProgramVector offset) {
        var forward = player.getLookAngle().normalize();
        var yaw = Math.toRadians(player.getYRot());
        var right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        var vertical = right.cross(forward).normalize();
        var position = player.position().add(right.scale(offset.x()))
                .add(vertical.scale(offset.y())).add(forward.scale(offset.z()));
        return new ProgramWorldPosition(player.level().dimension().identifier(), position.x, position.y, position.z);
    }

    private ProgramWorldPosition targetOrigin(Object target, TeleportProgramNodeCatalog.TargetType type) {
        return switch (type) {
            case ENTITY -> {
                var entity = target instanceof ProgramProjection projection
                        ? projection.requireEntity(player)
                        : target instanceof Entity candidate && candidate.isAlive() && !candidate.isRemoved()
                        && (targets.sameUsableLevel(candidate)
                        || ProgramSpacePolicy.canProject(player))
                        ? candidate
                        : requireEntityTarget(target);
                yield new ProgramWorldPosition(entity.level().dimension().identifier(),
                        entity.getX(), entity.getY(), entity.getZ());
            }
            case BLOCK -> {
                if (!(target instanceof ProgramBlockPosition block)) throw ProgramProjection.unavailable();
                yield block.center();
            }
            case STRUCTURE -> {
                if (!(target instanceof ProgramStructureReference reference)) throw ProgramProjection.unavailable();
                var motion = targets.structureMotion(reference).orElseThrow(ProgramProjection::unavailable);
                var center = motion.pose().localToWorldPoint(motion.localCenterOfMass());
                yield new ProgramWorldPosition(reference.reference().dimension(), center.x, center.y, center.z);
            }
        };
    }

    @Override
    public boolean isSpaceSafe(Object entityReference, ProgramWorldPosition position) {
        if (entityReference instanceof ProgramProjection
                || entityReference instanceof Entity entity && needsProjection(entity, position)) {
            return safeProjectedDestination(projectedSubject(entityReference), ProgramProjection.requirePoint(player, position));
        }
        var entity = requireEntityTarget(entityReference);
        var destination = targets.requireLocalPosition(position);
        var block = BlockPos.containing(destination);
        if (!player.level().isLoaded(block)) return false;
        var moved = entity.getBoundingBox().move(destination.subtract(entity.position()));
        return player.level().getWorldBorder().isWithinBounds(moved)
                && player.level().noCollision(entity, moved);
    }

    private boolean needsProjection(Entity target, ProgramWorldPosition destination) {
        return ProgramSpacePolicy.canProject(player)
                && (target.level() != player.level()
                || !destination.dimension().equals(player.level().dimension().identifier())
                || !actionReach.permitsStep(target.position(), new Vec3(destination.x(), destination.y(), destination.z())));
    }

    private Entity projectedSubject(Object reference) {
        if (reference instanceof ProgramProjection projection) return projection.requireEntity(player);
        if (reference == player) return player;
        if (reference instanceof Entity entity && entity.isAlive() && !entity.isRemoved()
                && entity.level() instanceof ServerLevel entityLevel
                && ProgramProjection.targetAny(player, entityLevel, entity.position(), entity) != null) {
            return entity;
        }
        throw ProgramProjection.unavailable();
    }

    private boolean safeProjectedDestination(Entity entity, ProgramProjection destination) {
        var point = destination.origin();
        var level = destination.level();
        var moved = entity.getBoundingBox().move(point.subtract(entity.position()));
        return !entity.isPassenger() && !entity.isVehicle()
                && !SpatialTransferProtection.isTeleportBlocked(player, entity)
                && destination.blockAvailable(player, false)
                && ProgramProjection.loadedArea(level, moved.inflate(1))
                && level.noCollision(entity, moved);
    }

    private ProgramActionTransaction.ProgramAction teleportProjected(Object reference,
                                                                     ProgramProjection destination, @Nullable ProgramDirection direction, float power) {
        var skill = Skills.QUICK_LOCATION_TELEPORT.get();
        var point = destination.origin();
        var level = destination.level();
        return new ProgramActionTransaction.ProgramAction() {
            @Override
            public void validate() {
                requireCasterReady(skill);
                var target = projectedSubject(reference);
                if (target != player) requireMovementAllowed(target);
                if (!safeProjectedDestination(target, destination)
                        || target != player && !EntityMotionGuard.canApplyMotionFrom(player, target))
                    throw ProgramProjection.unavailable();
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                validate();
                var target = projectedSubject(reference);
                var origin = (ServerLevel) target.level();
                var start = target.position();
                var motion = target.getDeltaMovement();
                var yaw = target.getYRot();
                var pitch = target.getXRot();
                var arrived = paidTeleport(skill, entityCost(power, start.distanceTo(point)), target, level, point, direction);
                setMotion(arrived);
                arrived.resetFallDistance();
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 9);
                return () -> {
                    if (arrived.level() == level && arrived.position().distanceToSqr(point) < 1.0e-8
                            && ProgramProjection.loadedArea(origin, arrived.getBoundingBox().move(start.subtract(point)).inflate(1))) {
                        restore(arrived, origin, start, motion, yaw, pitch);
                    }
                };
            }
        };
    }

    private ProgramActionTransaction.ProgramAction teleportStructureAction(
            Object targetReference, Object destinationReference, @Nullable ProgramDirection direction, float power
    ) {
        ProgramPowerScale.require(power);
        if (!(targetReference instanceof ProgramStructureReference reference)) {
            throw new IllegalArgumentException("Teleport target must be a physical structure");
        }
        var destination = destinationPosition(destinationReference);
        return new ProgramActionTransaction.ProgramAction() {
            private StructureTeleports.@Nullable Request request;
            private StructureTeleports.@Nullable Request restore;
            private double distance;

            @Override
            public void validate() {
                requireCasterReady(Skills.QUICK_LOCATION_TELEPORT.get());
                if (!destination.dimension().equals(player.level().dimension().identifier())) {
                    throw new IllegalArgumentException("Physical structure teleport cannot migrate dimensions");
                }
                var motion = targets.structureMotion(reference).orElseThrow(() ->
                        new IllegalArgumentException("Teleport structure is unavailable or outside query range"));
                var center = motion.pose().localToWorldPoint(motion.localCenterOfMass());
                var canProject = ProgramSpacePolicy.canProject(player);
                if (!actionReach.permitsPoint(player.level(), center)) {
                    throw new IllegalArgumentException("Teleport structure is outside action range");
                }
                var point = canProject
                        ? targets.requireSameDimensionPosition(destination)
                        : targets.requireLocalPosition(destination);
                if (canProject && !actionReach.permitsPoint(player.level(), point)) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, "destination", null);
                }
                distance = center.distanceTo(point);
                if (!canProject && !actionReach.permitsStep(center, point)) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, "destination", null);
                }
                var rotation = direction == null ? null : new StructurePose(Vec3.ZERO,
                        new Quaterniond().rotationYXZ(Math.toRadians(-rotationYaw(direction)),
                                Math.toRadians(rotationPitch(direction)), 0));
                request = new StructureTeleports.Request(reference.reference(), reference.runtimeId(), point, rotation);
                restore = new StructureTeleports.Request(reference.reference(), reference.runtimeId(), center, motion.pose());
                if (StructureTeleports.check(player.level(), player, request) != StructureTeleports.Result.READY) {
                    throw new IllegalArgumentException("Structure teleport destination is unavailable, occupied or unsafe");
                }
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                validate();
                charge(Skills.QUICK_LOCATION_TELEPORT.get(), entityCost(power, distance));
                if (StructureTeleports.teleport(player.level(), player, Objects.requireNonNull(request)) != StructureTeleports.Result.TELEPORTED) {
                    throw new IllegalStateException("Structure teleport was rejected");
                }
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 9);
                var compensation = Objects.requireNonNull(restore);
                return () -> {
                    if (StructureTeleports.teleport(player.level(), player, compensation) != StructureTeleports.Result.TELEPORTED) {
                        throw new IllegalStateException("Unable to safely compensate structure teleport");
                    }
                };
            }
        };
    }

    private ProgramActionTransaction.ProgramAction teleportBlockAction(
            Object sourceReference,
            Object destinationReference,
            @Nullable ProgramDirection direction,
            float power
    ) {
        if (!(sourceReference instanceof ProgramBlockPosition sourceBlock)) throw ProgramProjection.unavailable();
        var sourceAddress = sourceBlock.center();
        var destinationAddress = destinationPosition(destinationReference);
        var remote = !sourceAddress.dimension().equals(player.level().dimension().identifier())
                || !sourceAddress.dimension().equals(destinationAddress.dimension())
                || destinationReference instanceof ProgramProjection
                || !actionReach.permitsStep(new Vec3(sourceAddress.x(), sourceAddress.y(), sourceAddress.z()),
                new Vec3(destinationAddress.x(), destinationAddress.y(), destinationAddress.z()));
        var from = remote ? ProgramProjection.requirePoint(player, sourceAddress) : null;
        var to = destinationReference instanceof ProgramProjection handle && !handle.isEntityProjection()
                ? handle
                : remote ? ProgramProjection.requirePoint(player, destinationAddress) : null;
        var level = from == null ? player.level() : from.level();
        var arrival = to == null ? level : to.level();
        return new ProgramActionTransaction.ProgramAction() {
            @Override
            public void validate() {
                prepareTransfer();
            }

            private BlockTransfer prepareTransfer() {
                requireCasterReady(Skills.QUICK_LOCATION_TELEPORT.get());
                var source = from == null ? requireLocalBlock(sourceReference) : from.requireBlock(player);
                var destination = to == null ? destinationBlock(destinationReference) : to.requireBlock(player);
                if (from != null && (!ProgramProjection.loadedArea(level, new AABB(source).inflate(1))
                        || !ProgramProjection.loadedArea(arrival, new AABB(destination).inflate(1)))) {
                    throw ProgramProjection.unavailable();
                }
                if (level == arrival && source.equals(destination)) {
                    throw new IllegalArgumentException("Teleport block source equals destination");
                }
                if (!remote && !actionReach.permitsStep(Vec3.atCenterOf(source), Vec3.atCenterOf(destination))) {
                    throw new IllegalArgumentException("Block teleport exceeds the category range");
                }
                requireEditableBlock(level, source);
                requireEditableBlock(arrival, destination);
                var state = level.getBlockState(source);
                if (state.isAir()
                        || state.getDestroySpeed(level, source) < 0.0f
                        || state.getBlock() instanceof GameMasterBlock
                        && !player.canUseGameMasterBlocks()) {
                    throw new IllegalArgumentException("Block teleport target is invalid");
                }
                var replacedState = arrival.getBlockState(destination);
                if (!replacedState.isAir()
                        && (replacedState.getDestroySpeed(arrival, destination) < 0.0f
                        || replacedState.getBlock() instanceof GameMasterBlock
                        && !player.canUseGameMasterBlocks())) {
                    throw new IllegalArgumentException(
                            "Block teleport destination cannot be replaced");
                }
                var rotated = orient(state, direction);
                if (!rotated.canSurvive(arrival, destination)) {
                    throw new IllegalArgumentException("Teleported block cannot survive at destination");
                }
                var blockEntity = level.getBlockEntity(source);
                var blockEntityTag = blockEntity == null ? null
                        : blockEntity.saveWithFullMetadata(level.registryAccess());
                var replacedBlockEntity = arrival.getBlockEntity(destination);
                var replacedBlockEntityTag = replacedBlockEntity == null ? null
                        : replacedBlockEntity.saveWithFullMetadata(arrival.registryAccess());
                return new BlockTransfer(source, destination, state, replacedState, blockEntityTag, replacedBlockEntityTag);
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                var plan = prepareTransfer();
                var source = plan.source();
                var destination = plan.destination();
                var state = plan.state();
                var replacedState = plan.replacedState();
                var blockEntityTag = plan.blockEntityTag();
                var replacedBlockEntityTag = plan.replacedBlockEntityTag();
                var movedState = orient(state, direction);
                var cost = entityCost(power, Math.sqrt(source.distSqr(destination))) * costMultiplier;
                if (!AbilitySystemServer.getSystem(player).tryTimedOccupationIf(player, cost,
                        Skills.QUICK_LOCATION_TELEPORT.get(), () -> {
                            moveBlock(plan, movedState);
                            return true;
                        })) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.INSUFFICIENT_CP, null);
                }
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 9);
                ProgramActionTransaction.Undo rollback = () -> {
                    if (!hasChunkAt(arrival, destination) || !hasChunkAt(level, source)) return;
                    if (arrival.getBlockState(destination).equals(movedState)) {
                        arrival.setBlock(destination, replacedState,
                                Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
                        restoreBlockEntity(arrival, destination, replacedState, replacedBlockEntityTag);
                    }
                    if (level.getBlockState(source).isAir()) {
                        level.setBlock(source, state,
                                Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
                        restoreBlockEntity(level, source, state, blockEntityTag);
                    }
                };
                try {

                    if (level != arrival) return rollback;
                    var completed = VectorSpaceRuntime.pendingBlockTransfer(level, source, destination, state.getBlock());
                    return new ProgramActionTransaction.Undo() {
                        @Override
                        public void close() throws Exception {
                            rollback.close();
                        }

                        @Override
                        public void released() {
                            completed.run();
                        }
                    };
                } catch (RuntimeException failure) {
                    AcademyCraft.LOGGER.warn("Failed to observe completed block teleport at {}", source, failure);
                    return rollback;
                }
            }

            private void moveBlock(BlockTransfer plan, BlockState movedState) {
                var source = plan.source();
                var destination = plan.destination();
                var state = plan.state();
                var replacedState = plan.replacedState();
                var blockEntityTag = plan.blockEntityTag();
                var replacedBlockEntityTag = plan.replacedBlockEntityTag();
                int flags = Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS;
                try {
                    if ((!replacedState.isAir() && !arrival.setBlock(destination, Blocks.AIR.defaultBlockState(), flags))
                            || !level.setBlock(source, Blocks.AIR.defaultBlockState(), flags)
                            || !arrival.setBlock(destination, movedState, flags)
                            || !level.getBlockState(source).isAir()
                            || !arrival.getBlockState(destination).is(movedState.getBlock())) {
                        throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "block", null);
                    }
                    restoreBlockEntity(arrival, destination, movedState, blockEntityTag);
                } catch (RuntimeException failure) {
                    level.setBlock(source, state, flags);
                    restoreBlockEntity(level, source, state, blockEntityTag);
                    arrival.setBlock(destination, replacedState, flags);
                    restoreBlockEntity(arrival, destination, replacedState, replacedBlockEntityTag);
                    throw failure;
                }
            }

            private record BlockTransfer(BlockPos source, BlockPos destination, BlockState state,
                                         BlockState replacedState,
                                         @Nullable CompoundTag blockEntityTag,
                                         @Nullable CompoundTag replacedBlockEntityTag) {
            }
        };
    }

    @Override
    public Optional<ProgramWorldPosition> positionOf(@Nullable Object entityReference) {
        return targets.positionOf(entityReference);
    }

    @Override
    public Optional<ProgramDirection> lookDirectionOf(@Nullable Object entityReference) {
        return targets.lookDirectionOf(entityReference);
    }

    @Override
    public List<?> entitiesAround(ProgramWorldPosition center, double radius) {
        return targets.entitiesAround(center, radius);
    }

    @Override
    public Optional<ProgramBlockPosition> raycastBlock(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        return targets.raycastBlock(origin, direction, maximumDistance);
    }

    @Override
    public Optional<Object> raycastEntity(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        return targets.raycastEntity(origin, direction, maximumDistance);
    }

    private ProgramActionTransaction.ProgramAction teleportAction(
            Entity target,
            ProgramWorldPosition destination,
            float power,
            Skill skill,
            double maximumDisplacement,
            float cost,
            boolean distanceScaledCost,
            boolean externallyMoved,
            boolean allowCollision,
            boolean remoteDestination,
            @Nullable ProgramDirection direction
    ) {
        Objects.requireNonNull(destination, "destination");
        ProgramPowerScale.require(power);
        record Arrival(Vec3 requested, ServerLevel level) {
        }
        return new PreparedProgramAction<Arrival>() {
            @Override
            protected Arrival prepare() {
                requireCasterReady(skill);
                requireTeleportable(target, externallyMoved);
                var destinationLevel = remoteDestination
                        ? requireDestinationLevel(destination)
                        : targets.level();
                var requested = remoteDestination
                        ? new Vec3(destination.x(), destination.y(), destination.z())
                        : targets.requireLocalPosition(destination);
                if (remoteDestination) {
                    var block = BlockPos.containing(requested);
                    if (!destinationLevel.isInWorldBounds(block)
                            || !destinationLevel.getWorldBorder().isWithinBounds(requested.x, requested.z)) {
                        throw new IllegalArgumentException("Teleport destination is outside the world bounds");
                    }
                    destinationLevel.getChunk(block.getX() >> 4, block.getZ() >> 4);
                }
                requireDestination(
                        target,
                        destinationLevel,
                        requested,
                        maximumDisplacement,
                        allowCollision,
                        !remoteDestination
                );
                return new Arrival(requested, destinationLevel);
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                var plan = prepared();
                var destinationLevel = plan.level();
                var requested = plan.requested();
                requireCasterReady(skill);
                requireTeleportable(target, externallyMoved);
                var resolvedDestination = requireDestination(
                        target,
                        destinationLevel,
                        requested,
                        maximumDisplacement,
                        allowCollision,
                        !remoteDestination
                );
                var origin = target.position();
                var originLevel = (ServerLevel) target.level();
                var previousMotion = target.getDeltaMovement();
                var previousYaw = target.getYRot();
                var previousPitch = target.getXRot();
                var actualCost = distanceScaledCost
                        ? distanceAdjustedCost(cost, origin.distanceTo(resolvedDestination))
                        : cost;
                var arrived = paidTeleport(skill, actualCost, target, destinationLevel, resolvedDestination, direction);
                setMotion(arrived);
                arrived.resetFallDistance();
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK,
                        skill == Skills.SELF_TELEPORT.get() ? 8 : 9);
                return () -> restore(
                        arrived, originLevel, origin, previousMotion, previousYaw, previousPitch);
            }
        };
    }

    private Entity requireEntityTarget(Object value) {
        if (!(value instanceof Entity entity) || !targets.sameUsableLevel(entity)) {
            throw new IllegalArgumentException("Entity target is invalid");
        }
        return entity;
    }

    private void requireCasterReady(Skill skill) {
        if (!player.isAlive()
                || player.hasDisconnected()
                || player.isSpectator()
                || !skill.isEnabled(player)) {
            throw new IllegalStateException("Required Teleport skill is unavailable");
        }
    }

    private void requireTeleportable(Entity target, boolean externallyMoved) {
        if (!targets.sameUsableLevel(target)
                || target.isSpectator()
                || target.isPassenger()
                || target.isVehicle()) {
            throw new IllegalArgumentException("Entity cannot be teleported by this program");
        }
        if (externallyMoved && !EntityMotionGuard.canApplyMotionFrom(player, target)) {
            throw new IllegalArgumentException("Entity rejected forced teleportation");
        }
    }

    private void requireMovementAllowed(Entity target) {
        if (target instanceof LivingEntity living
                && CtaFriendlyFireWhitelist.shouldProtect(player, living)) {
            throw new IllegalArgumentException("Friendly-fire policy protects the target");
        }
    }

    private Vec3 requireSafeDestination(
            Entity target,
            ServerLevel level,
            Vec3 requested,
            double maximumDisplacement,
            boolean limitDistance
    ) {
        var safe = TeleportSafety.findSafe(target, level, requested);
        if (safe == null) {
            throw new IllegalArgumentException("Teleport destination is not safe and loaded");
        }
        if (limitDistance && (!actionReach.permitsStep(target.position(), safe)
                || safe.distanceToSqr(target.position()) > maximumDisplacement * maximumDisplacement)) {
            throw new IllegalArgumentException("Teleport exceeds the category range");
        }
        return safe;
    }

    @Override
    public ProgramActionTransaction.ProgramAction teleportBlockOrItem(
            ProgramBlockPosition position,
            int hotbarSlot,
            TeleportProgramNodeCatalog.BlockItemTeleportMode mode
    ) {
        Objects.requireNonNull(mode, "mode");
        return teleportBlockOrItem(position, hotbarSlot, mode, false);
    }

    @Override
    public ProgramActionTransaction.ProgramAction teleportBlockOrItem(
            ProgramBlockPosition position, int hotbarSlot,
            TeleportProgramNodeCatalog.BlockItemTeleportMode mode, boolean damage
    ) {
        return teleportBlockOrItem(position, hotbarSlot, mode, damage, ProgramPowerScale.DEFAULT);
    }

    @Override
    public ProgramActionTransaction.ProgramAction teleportBlockOrItem(
            ProgramBlockPosition position, int hotbarSlot,
            TeleportProgramNodeCatalog.BlockItemTeleportMode mode, boolean damage, float power
    ) {
        return teleportBlockOrItem(position, hotbarSlot, mode, damage, power, null);
    }

    @Override
    public ProgramActionTransaction.ProgramAction teleportBlockOrItem(
            ProgramBlockPosition position, int hotbarSlot,
            TeleportProgramNodeCatalog.BlockItemTeleportMode mode, boolean damage, float power,
            @Nullable ProgramDirection direction
    ) {
        return mode == TeleportProgramNodeCatalog.BlockItemTeleportMode.PLACE
                ? placeBlockOrItem(position, hotbarSlot, damage, direction)
                : collectBlockAndItems(position);
    }

    private ProgramActionTransaction.ProgramAction placeBlockOrItem(
            ProgramBlockPosition position,
            int hotbarSlot,
            boolean damage,
            @Nullable ProgramDirection direction
    ) {
        var projection = actionReach.projection(position.center());
        var level = projection == null ? player.level() : projection.level();
        return new ProgramActionTransaction.ProgramAction() {
            private @Nullable BlockPos target;
            private int inventorySlot;
            private @Nullable BlockState replacedState;
            private @Nullable CompoundTag replacedBlockEntityTag;
            private @Nullable ItemStack transmitted;
            private @Nullable TeleportPlacement placement;

            @Override
            public void validate() {
                requireCasterReady(Skills.SELF_TELEPORT.get());
                target = inventoryTransferPoint(position, projection);
                requireEditableBlock(level, target);
                inventorySlot = resolveHotbarSlot(hotbarSlot);
                transmitted = player.getInventory().getItem(inventorySlot).copyWithCount(1);
                if (transmitted.isEmpty()) {
                    var diagnostic = hotbarSlot == 0
                            ? ProgramVmDiagnostic.TELEPORT_HOTBAR_SELECTED_EMPTY
                            : ProgramVmDiagnostic.TELEPORT_HOTBAR_SLOT_EMPTY;
                    throw new ProgramActionFailure(diagnostic, "slot", null);
                }
                replacedState = level.getBlockState(target);
                requireBreakable(level, target, replacedState);
                var replacedBlockEntity = level.getBlockEntity(target);
                replacedBlockEntityTag = replacedBlockEntity == null ? null
                        : replacedBlockEntity.saveWithFullMetadata(level.registryAccess());
                placement = transmitted.getItem() instanceof BlockItem
                        ? new TeleportPlacement(level, player, transmitted, target, direction) : null;
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                validate();
                var target = Objects.requireNonNull(this.target);
                var replacedState = Objects.requireNonNull(this.replacedState);
                var transmitted = Objects.requireNonNull(this.transmitted);
                var inventory = snapshotInventory();
                var spawned = new ArrayList<ItemEntity>();
                var rawDamage = damage ? blockItemRawDamage(level, target, transmitted) : 0.0f;
                var needle = damage && NeedleDamage.isNeedle(transmitted);
                var itemDamage = needle ? 1.0f + NeedleDamage.ironSwordBonus() : rawDamage;
                var damagePlan = damage
                        ? planDamageAtTarget(itemDamage, 1.0f, entitiesTouchingBlockCell(level, target))
                        : List.<BlockItemDamage>of();
                var transfer = new Object() {
                    boolean started;
                };
                try {
                    var paid = AbilitySystemServer.getSystem(player).tryTimedOccupationIf(player,
                            blockItemTeleportCost(damagePlan.isEmpty() ? 0 : rawDamage) * costMultiplier,
                            Skills.SELF_TELEPORT.get(), () -> {
                                transfer.started = true;
                                if (placement == null || !placement.keepDestination(replacedState)) {
                                    var drops = removeBlockCollectingDrops(level, target, replacedState, transmitted);
                                    for (var drop : drops) spawned.add(spawnItem(level, target, drop));
                                }
                                var source = player.getInventory().getItem(inventorySlot);
                                if (!player.isCreative()) source.shrink(1);
                                if (transmitted.getItem() instanceof BlockItem blockItem) {
                                    Objects.requireNonNull(placement).place(blockItem, pos -> requireEditableBlock(level, pos));
                                } else {
                                    spawned.add(spawnItem(level, target, transmitted));
                                }
                                return true;
                            });
                    if (!paid) throw new ProgramActionFailure(ProgramVmDiagnostic.INSUFFICIENT_CP, null);
                    if (placement != null) placement.commit();
                    if (projection == null) damageAtTarget(damagePlan, needle);
                    else for (var hit : damagePlan) {
                        if (!(hit.target() instanceof LivingEntity living)) continue;
                        var handle = ProgramProjection.target(player, level, projection.origin(), living);
                        if (handle != null) damageAtTarget(List.of(hit), needle, handle);
                    }
                    player.getInventory().setChanged();

                    return ProgramActionTransaction.Undo.NONE;
                } catch (RuntimeException exception) {
                    if (!transfer.started) throw exception;
                    spawned.forEach(Entity::discard);
                    if (placement != null) placement.rollback();
                    level.setBlock(target, replacedState,
                            Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
                    restoreBlockEntity(level, target, replacedState, replacedBlockEntityTag);
                    restoreInventory(inventory);
                    throw exception;
                }
            }
        };
    }

    private ProgramActionTransaction.ProgramAction collectBlockAndItems(
            ProgramBlockPosition position
    ) {
        var projection = actionReach.projection(position.center());
        var level = projection == null ? player.level() : projection.level();
        return new ProgramActionTransaction.ProgramAction() {
            private @Nullable BlockPos target;
            private @Nullable BlockState state;
            private @Nullable CompoundTag blockEntityTag;

            @Override
            public void validate() {
                requireCasterReady(Skills.SELF_TELEPORT.get());
                target = inventoryTransferPoint(position, projection);
                requireEditableBlock(level, target);
                state = level.getBlockState(target);
                requireBreakable(level, target, state);
                var blockEntity = level.getBlockEntity(target);
                blockEntityTag = blockEntity == null ? null
                        : blockEntity.saveWithFullMetadata(level.registryAccess());
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                validate();
                var target = Objects.requireNonNull(this.target);
                var state = Objects.requireNonNull(this.state);
                var inventory = snapshotInventory();
                var nearby = level.getEntitiesOfClass(
                        ItemEntity.class, new AABB(target), Entity::isAlive);
                var removed = nearby.stream()
                        .map(item -> new RemovedItem(item.getItem().copy(), item.position()))
                        .toList();
                var transfer = new Object() {
                    boolean started;
                };
                try {
                    var paid = AbilitySystemServer.getSystem(player).tryTimedOccupationIf(player,
                            BLOCK_ITEM_BASE_CP_COST * costMultiplier, Skills.SELF_TELEPORT.get(), () -> {
                                transfer.started = true;
                                var collected = new ArrayList<>(removeBlockCollectingDrops(
                                        level, target, state, player.getMainHandItem()));
                                removed.forEach(item -> collected.add(item.stack.copy()));
                                for (var stack : collected) addToInventory(stack);
                                return true;
                            });
                    if (!paid) throw new ProgramActionFailure(ProgramVmDiagnostic.INSUFFICIENT_CP, null);
                } catch (RuntimeException exception) {

                    if (transfer.started) {
                        restoreInventory(inventory);
                        level.setBlock(target, state,
                                Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
                        restoreBlockEntity(level, target, state, blockEntityTag);
                        for (var index = 0; index < nearby.size(); index++) {
                            if (!nearby.get(index).isAlive()) respawn(removed.get(index));
                        }
                    }
                    throw exception;
                }
                nearby.forEach(Entity::discard);
                player.getInventory().setChanged();
                var originalTag = blockEntityTag;
                var after = snapshotInventory();
                return new ProgramActionTransaction.Undo() {
                    private boolean restored;

                    @Override
                    public void close() {
                        if (restored) return;
                        if (!level.getBlockState(target).isAir()
                                || !ItemStack.listMatches(after, snapshotInventory())) {
                            throw new IllegalStateException("Collection changed before rollback");
                        }
                        restored = true;
                        if (!state.isAir()) {
                            level.setBlock(target, state, Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
                            restoreBlockEntity(level, target, state, originalTag);
                        }
                        restoreInventory(inventory);
                        removed.forEach(item -> respawn(item));
                    }
                };
            }

            private void respawn(RemovedItem item) {
                var restored = new ItemEntity(
                        level, item.position.x, item.position.y, item.position.z,
                        item.stack.copy());
                restored.setDeltaMovement(Vec3.ZERO);
                level.addFreshEntity(restored);
            }
        };
    }

    private Vec3 requireDestination(
            Entity target,
            ServerLevel level,
            Vec3 requested,
            double maximumDisplacement,
            boolean allowCollision,
            boolean limitDistance
    ) {
        if (!allowCollision) {
            return requireSafeDestination(
                    target, level, requested, maximumDisplacement, limitDistance);
        }
        var block = BlockPos.containing(requested);
        if (!level.isLoaded(block)) {
            throw new IllegalArgumentException("Teleport destination is not loaded");
        }
        if (limitDistance && (!actionReach.permitsStep(target.position(), requested)
                || requested.distanceToSqr(target.position()) > maximumDisplacement * maximumDisplacement)) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, "destination", null);
        }
        var moved = target.getBoundingBox().move(requested.subtract(target.position()));
        if (!level.getWorldBorder().isWithinBounds(moved)) {
            throw new IllegalArgumentException("Teleport destination is outside the world border");
        }
        return requested;
    }

    private void requireEntityInRange(Entity entity) {
        if (!actionReach.contains(entity.position())) {
            throw new IllegalArgumentException("Entity target is outside program range");
        }
    }

    private void charge(Skill skill, float cost) {
        if (!AbilitySystemServer.getSystem(player).tryTimedOccupation(
                player, cost * costMultiplier, skill)) {
            throw new IllegalStateException("Insufficient CP for Teleport program action");
        }
    }

    private Entity paidTeleport(Skill skill, float cost, Entity target, ServerLevel level, Vec3 point,
                                @Nullable ProgramDirection direction) {
        var result = new @Nullable Entity[1];
        if (!AbilitySystemServer.getSystem(player).tryTimedOccupationIf(player, cost * costMultiplier, skill, () -> {
            result[0] = teleport(target, level, point, direction);
            if (result[0] == null) throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "entity", null);
            return true;
        })) throw new ProgramActionFailure(ProgramVmDiagnostic.INSUFFICIENT_CP, null);
        var arrived = result[0];
        if (arrived == null) throw new IllegalStateException("Payment completed without teleporting the target");
        return arrived;
    }

    private @Nullable Entity teleport(
            Entity entity, ServerLevel level, Vec3 destination, @Nullable ProgramDirection direction
    ) {
        return EntityMotionGuard.callWithMotionSource(
                player,
                () -> direction == null
                        ? TeleportSync.teleportInstantlyAndResolve(entity, level, destination)
                        : TeleportSync.teleportInstantlyAndResolve(entity, level, destination,
                        rotationYaw(direction), rotationPitch(direction))
        );
    }

    private void setMotion(Entity entity) {
        var motion = Vec3.ZERO;
        EntityMotionGuard.runWithMotionSource(player, () -> entity.setDeltaMovement(motion));
        entity.hurtMarked = true;
        syncMotion(entity);
    }

    private ProgramWorldPosition destinationPosition(Object value) {
        return switch (value) {
            case ProgramWorldPosition world -> world;
            case ProgramBlockPosition(var dimension, var x, var y, var z) ->
                    new ProgramWorldPosition(dimension, x + 0.5, y, z + 0.5);
            case ProgramProjection handle -> {
                if (handle.isEntityProjection()) {
                    var entity = handle.requireEntity(player);
                    yield new ProgramWorldPosition(entity.level().dimension().identifier(),
                            entity.getX(), entity.getY(), entity.getZ());
                }
                var origin = handle.origin();
                yield new ProgramWorldPosition(handle.level().dimension().identifier(), origin.x, origin.y, origin.z);
            }
            case Entity entity -> {
                if (!entity.isAlive() || entity.isRemoved()) {
                    throw new IllegalArgumentException("Teleport destination entity is unavailable");
                }
                yield new ProgramWorldPosition(entity.level().dimension().identifier(),
                        entity.getX(), entity.getY(), entity.getZ());
            }
            case null, default ->
                    throw new IllegalArgumentException("Teleport destination must be a block, entity, or world position");
        };
    }

    private ServerLevel requireDestinationLevel(ProgramWorldPosition destination) {
        var key = ResourceKey.create(Registries.DIMENSION, destination.dimension());
        var level = player.level().getServer().getLevel(key);
        if (level == null) {
            throw new IllegalArgumentException("Teleport destination dimension is unavailable");
        }
        return level;
    }

    private BlockPos destinationBlock(Object value) {
        if (value instanceof ProgramBlockPosition block) return requireLocalBlock(block);
        return requireLocalBlock(ProgramBlockPosition.containing(destinationPosition(value)));
    }

    private BlockPos requireLocalBlock(Object value) {
        if (!(value instanceof ProgramBlockPosition(var dimension, var x, var y, var z))
                || !dimension.equals(player.level().dimension().identifier())) {
            throw new IllegalArgumentException("Teleport block is in another dimension");
        }
        var position = new BlockPos(x, y, z);
        if (!player.level().isLoaded(position)
                || !actionReach.contains(Vec3.atCenterOf(position))) {
            throw new IllegalArgumentException("Teleport block is outside program range");
        }
        return position;
    }

    private BlockPos inventoryTransferPoint(ProgramBlockPosition position, @Nullable ProgramProjection projection) {
        if (projection == null) return requireLocalBlock(position);
        var pos = projection.requireBlock(player);
        if (!ProgramProjection.loadedArea(projection.level(), new AABB(pos).inflate(1)))
            throw ProgramProjection.unavailable();
        return pos;
    }

    private void requireEditableBlock(ServerLevel level, BlockPos position) {
        if (!level.mayInteract(player, position)
                || player.blockActionRestricted(
                level, position, player.gameMode.getGameModeForPlayer())) {
            throw new IllegalArgumentException("Teleport block is protected");
        }
    }

    private int resolveHotbarSlot(int configuredSlot) {
        if (configuredSlot == 0) return player.getInventory().getSelectedSlot();
        if (configuredSlot < 1 || configuredSlot > 9) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.TELEPORT_HOTBAR_SLOT_OUT_OF_RANGE, "slot", null);
        }
        return configuredSlot - 1;
    }

    private void requireBreakable(ServerLevel level, BlockPos position, BlockState state) {
        if (state.isAir()) return;
        if (state.getDestroySpeed(level, position) < 0.0f
                || state.getBlock() instanceof GameMasterBlock
                && !player.canUseGameMasterBlocks()) {
            throw new IllegalArgumentException("Teleport target block cannot be broken");
        }
    }

    private List<ItemStack> removeBlockCollectingDrops(ServerLevel level, BlockPos position, BlockState state, ItemStack tool) {
        var result = new ArrayList<>(blockDrops(level, position, state, tool));

        try (var capture = BlockItemDropCapture.capture(level)) {
            if (!state.isAir() && !level.setBlock(position, Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS)) {
                throw new IllegalStateException("Unable to break collected block");
            }
            result.addAll(capture.drops());
        }
        return result;
    }

    private List<ItemStack> blockDrops(
            ServerLevel level,
            BlockPos position,
            BlockState state,
            ItemStack tool
    ) {
        if (state.isAir()) return List.of();
        return AbilityBlockDrops.getDrops(player,
                state,
                level,
                position,
                level.getBlockEntity(position),
                player,
                tool
        );
    }

    private ItemEntity spawnItem(ServerLevel level, BlockPos position, ItemStack stack) {
        if (stack.isEmpty()) {
            throw new IllegalArgumentException("Cannot teleport an empty item stack");
        }
        var center = Vec3.atCenterOf(position);
        var item = new ItemEntity(
                level, center.x, center.y, center.z, stack.copy());
        item.setDeltaMovement(Vec3.ZERO);
        item.setDefaultPickUpDelay();
        item.setThrower(player);
        if (!level.addFreshEntity(item)) {
            throw new IllegalStateException("Unable to spawn teleported item");
        }
        return item;
    }

    private List<ItemStack> snapshotInventory() {
        var inventory = player.getInventory();
        var snapshot = new ArrayList<ItemStack>(inventory.getContainerSize());
        for (var slot = 0; slot < inventory.getContainerSize(); slot++) {
            snapshot.add(inventory.getItem(slot).copy());
        }
        return List.copyOf(snapshot);
    }

    private void restoreInventory(List<ItemStack> snapshot) {
        var inventory = player.getInventory();
        for (var slot = 0; slot < Math.min(snapshot.size(), inventory.getContainerSize()); slot++) {
            inventory.setItem(slot, snapshot.get(slot).copy());
        }
        inventory.setChanged();
    }

    private void addToInventory(ItemStack value) {
        if (value.isEmpty()) return;
        var remaining = value.copy();
        player.getInventory().add(remaining);
        if (!remaining.isEmpty()) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.INVENTORY_FULL, null);
        }
    }

    private List<Entity> entitiesTouchingBlockCell(ServerLevel level, BlockPos target) {
        var cell = new AABB(target);
        return List.copyOf(level.getEntities(
                player,
                cell.inflate(BLOCK_CELL_CONTACT_EPSILON),
                entity -> entity.isAlive()
                        && !(entity instanceof ItemEntity || entity instanceof ExperienceOrb || entity instanceof ErosionFragment)
                        && touchesBlockCell(entity.getBoundingBox(), cell)
        ));
    }

    private float blockItemRawDamage(ServerLevel level, BlockPos target, ItemStack transmitted) {
        if (!(transmitted.getItem() instanceof BlockItem blockItem)) return 0.0f;
        return blockItemHardnessDamage(blockItem.getBlock().defaultBlockState().getDestroySpeed(level, target));
    }

    @Override
    public ProgramActionTransaction.ProgramAction spatialImpact(Object reference, float power, boolean damage, int durationTicks) {
        return () -> {
            requireCasterReady(Skills.SELF_TELEPORT.get());
            var projection = reference instanceof ProgramProjection handle ? handle : null;
            Entity target;
            if (projection != null) {
                target = projection.requireHostileLiving(player);
            } else if (reference instanceof LivingEntity living && living.isAlive() && !living.isRemoved()
                    && (living.level() != player.level() || !actionReach.contains(living.position()))
                    && ProgramSpacePolicy.canProject(player)
                    && living.level() instanceof ServerLevel targetLevel) {
                projection = ProgramProjection.target(player, targetLevel, living.position(), living);
                if (projection == null) throw ProgramProjection.unavailable();
                target = living;
            } else {
                target = requireEntityTarget(reference);
                requireEntityInRange(target);
            }
            if (!(target instanceof LivingEntity living)) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "entity");
            }
            if (living == player) {
                if (damage) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.SPATIAL_INTERFERENCE_SELF_DAMAGE, "entity", null);
                }
            } else if (PvpSetting.shouldPrevent(player, living) || CtaFriendlyFireWhitelist.shouldProtect(player, living)) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_PROTECTED, "entity");
            }
            charge(Skills.SELF_TELEPORT.get(), ProgramPowerScale.cost(10.0f, power));
            var undo = SpatialInterference.suppress(living, durationTicks);
            if (damage)
                damageAtTarget(planDamageAtTarget(0, ProgramPowerScale.damageMultiplier(power), List.of(target)),
                        false, projection);
            return undo::run;
        };
    }

    private List<BlockItemDamage> planDamageAtTarget(
            float rawDamage,
            float damageScale,
            List<Entity> damageTargets
    ) {
        var result = new ArrayList<BlockItemDamage>();
        var playerDamageMultiplier = AbilitySystemServer.getSystem(player)
                .getPlayerDamageMultiplier(player.getUUID());
        var hardnessOrItemDamage = blockItemBaseDamage(rawDamage * damageScale)
                * playerDamageMultiplier;
        for (var entity : damageTargets) {
            if (!entity.isAlive() || PvpSetting.shouldPrevent(player, entity)) continue;
            if (entity instanceof LivingEntity living) {
                if (CtaFriendlyFireWhitelist.shouldProtect(player, living)) continue;
                var maxHealthDamage = Math.max(0.0f, living.getMaxHealth())
                        * BLOCK_ITEM_MAX_HEALTH_DAMAGE_RATIO * damageScale;
                var baseDamage = Math.max(hardnessOrItemDamage, maxHealthDamage);

                var maxHealthPart = maxHealthDamage >= hardnessOrItemDamage ? maxHealthDamage : 0.0f;
                if (baseDamage > 0.0f) {
                    result.add(new BlockItemDamage(entity, baseDamage, maxHealthPart));
                }
                continue;
            }
            if (hardnessOrItemDamage > 0.0f) result.add(new BlockItemDamage(entity, hardnessOrItemDamage, 0.0f));
        }
        return List.copyOf(result);
    }

    private void damageAtTarget(List<BlockItemDamage> damagePlan, boolean needle) {
        damageAtTarget(damagePlan, needle, null);
    }

    private void damageAtTarget(List<BlockItemDamage> damagePlan, boolean needle, @Nullable ProgramProjection projection) {
        if (damagePlan.isEmpty()) return;
        var original = SkillDamageSource.of(player, Skills.SELF_TELEPORT.get(), DamageTypes.SPACE_DAMAGE);
        var source = needle ? new NeedleDamage(original) : original;
        var level = projection == null ? targets.level() : projection.level();
        for (var damage : damagePlan) {
            if (damage.target().isAlive()) {

                var amount = needle && !(damage.target() instanceof LivingEntity)
                        ? NeedleDamage.finalDamage(damage.baseDamage()) : damage.baseDamage();
                if (!needle && damage.target() instanceof LivingEntity living) {
                    ProgramDamage.hurt(ProgramDamage.capture(), living, source, amount, damage.maxHealthPart(), projection,
                            () -> DamageComposition.hurt(living, level, source, amount, damage.maxHealthPart()));
                } else {
                    DamageComposition.hurt(damage.target(), level, source, amount, damage.maxHealthPart());
                }
            }
        }
    }

    private record RemovedItem(ItemStack stack, Vec3 position) {
    }

    private record BlockItemDamage(Entity target, float baseDamage, float maxHealthPart) {
    }
}
