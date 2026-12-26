package org.academy.internal.common.ability.meltdowner.program;

import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.util.LevelUtil;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.Skills;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.common.ability.meltdowner.beam.MeltdownerBeamActions;
import org.academy.internal.common.ability.meltdowner.beam.ProgramBeamRuntime;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferServer;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.Point;
import org.academy.internal.common.ability.meltdowner.skills.lv1.SingleHighSpeedElectronBeam;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.academy.internal.common.ability.program.ProgramActionFailure;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;
import org.academy.internal.common.ability.shared.linear.LinearSegment;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Authoritative Minecraft-server adapter for Meltdowner programs.
 */
public final class ServerMeltdownerProgramRuntime implements MeltdownerProgramRuntime, ForwardingProgramTargetResolver {
    public static final double MAX_QUERY_RANGE = AbilityProgramSpatialRanges.forCategory(
            MeltdownerProgramNodeCatalog.MELTDOWNER).queryRange();
    public static final double MAX_ACTION_RANGE = AbilityProgramSpatialRanges.forCategory(
            MeltdownerProgramNodeCatalog.MELTDOWNER).actionRange();
    public static final int MAX_QUERY_RESULTS = ProgramFactor.Collection.MAX_MEMBERS;

    private final ServerPlayer player;
    private final float costMultiplier;
    private final ServerProgramTargetResolver targets;
    private final ProgramReach actionReach;
    @Override
    public @NonNull ProgramTargetResolver targetResolver() {
        return targets;
    }

    public ServerMeltdownerProgramRuntime(ServerPlayer player) {
        this(player, 1.0f);
    }

    public ServerMeltdownerProgramRuntime(ServerPlayer player, float costMultiplier) {
        this.player = Objects.requireNonNull(player, "player");
        this.costMultiplier = requireCostMultiplier(costMultiplier);
        targets = new ServerProgramTargetResolver(player, MeltdownerProgramNodeCatalog.MELTDOWNER, MAX_QUERY_RESULTS);
        actionReach = ProgramReach.action(player, MeltdownerProgramNodeCatalog.MELTDOWNER);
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
    public Optional<ProgramWorldPosition> spatialAddress(MeltdownerProgramNodeCatalog.AddressSource source, int index) {
        requireCasterReady(Skills.ZERO_DIMENSION_POINT.get());
        var profile = ZeroDimensionTransferServer.profile(player);
        var settings = profile.settings();
        Point address = switch (source) {
            case REMOTE -> settings.remote();
            case FIRST_CORNER -> settings.first();
            case SECOND_CORNER -> settings.second();
            case BOOKMARK -> index >= 1 && index <= profile.marks().size() ? profile.marks().get(index - 1).point() : null;
            case LANDING -> Point.of(ZeroDimensionTransferServer.landingAddress(player, settings));
        };
        return Optional.ofNullable(address).map(p -> new ProgramWorldPosition(Identifier.parse(p.dimension()), p.x(), p.y(), p.z()));
    }

    @Override
    public ProgramActionTransaction.ProgramAction dimensionCut(ProgramDirection direction, @Nullable ProgramDirection planeNormal) {
        return dimensionCut(direction, planeNormal, ProgramPowerScale.DEFAULT);
    }

    @Override
    public ProgramActionTransaction.ProgramAction dimensionCut(ProgramDirection direction,
            @Nullable ProgramDirection planeNormal, float power) {
        var forward = normalize(direction);
        var normal = planeNormal == null ? null : normalize(planeNormal);
        var damageScale = ProgramPowerScale.damageMultiplier(power);
        var costScale = ProgramPowerScale.costMultiplier(power) * costMultiplier;
        return () -> {
            requireCasterReady(Skills.ZERO_DIMENSION_POINT.get());
            if (!ZeroDimensionPoint.Server.tryCast(player, forward, normal, costScale, damageScale)) {
                throw new IllegalStateException("Zero-Dimension cut was rejected");
            }
            return ProgramActionTransaction.Undo.NONE;
        };
    }

    @Override
    public SpatialTransferOperations.Handle prepareTransfer(boolean blocks, ProgramWorldPosition source,
            ProgramWorldPosition destination, @Nullable Object entityReference,
            @Nullable ProgramWorldPosition secondCorner,
            MeltdownerProgramNodeCatalog.TransferConfiguration configuration, java.util.function.BooleanSupplier active) {
        requireCasterReady(Skills.ZERO_DIMENSION_POINT.get());
        if (org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)) {
            var from = ProgramProjection.requirePoint(player, source);
            var to = ProgramProjection.requirePoint(player, destination);
            var previous = active;
            active = () -> previous.getAsBoolean() && from.validOrigin(player) && to.validOrigin(player);
        }
        var sourceAddress = address(source);
        var destinationAddress = address(destination);
        List<BlockPos> cells = List.of();
        if (blocks) {
            if (secondCorner != null && !source.dimension().equals(secondCorner.dimension())) {
                throw new IllegalArgumentException("Block corners must share the source dimension");
            }
            var first = BlockPos.containing(sourceAddress.position());
            var last = secondCorner == null ? first.offset(configuration.width() - 1, configuration.height() - 1, configuration.depth() - 1)
                    : BlockPos.containing(secondCorner.x(), secondCorner.y(), secondCorner.z());
            cells = ZeroDimensionTransferData.selection(first, last, ZeroDimensionTransferServer.maximumSpan(player));
        }
        java.util.UUID target = null;
        if (entityReference instanceof ProgramProjection projection) {
            var entity = projection.requireEntity(player);
            var previous = active;
            active = () -> previous.getAsBoolean() && projection.permitsEntity(player, entity, true);
            entityReference = entity;
        }
        if (entityReference instanceof java.util.UUID id) {
            target = id;
        } else if (entityReference != null) {
            if (!(entityReference instanceof Entity entity) || !entity.isAlive() || entity.isRemoved()
                    || entity.level().dimension() != sourceAddress.dimension()
                    || entity.position().distanceToSqr(sourceAddress.position()) > 4) {
                throw new IllegalArgumentException("Spatial entity reference does not belong to the selected source");
            }
            target = entity.getUUID();
        }
        return ZeroDimensionTransferServer.prepareProgram(player, new SpatialTransferOperations.Request(
                blocks ? SpatialTransferOperations.Kind.BLOCKS : SpatialTransferOperations.Kind.ENTITY,
                sourceAddress, destinationAddress, target, cells, net.minecraft.world.level.block.Rotation.values()[configuration.rotation()],
                configuration.fetch(), false, false), active, costMultiplier);
    }

    private static EntitySpatialTransfers.Address address(ProgramWorldPosition position) {
        return new EntitySpatialTransfers.Address(ResourceKey.create(Registries.DIMENSION, position.dimension()),
                new Vec3(position.x(), position.y(), position.z()));
    }

    @Override
    public @NonNull Optional<ProgramBlockPosition> lookBlockTarget() {
        return targets.lookBlockTarget();
    }

    @Override
    public ProgramActionTransaction.ProgramAction fireElectronBeam(
            @Nullable ProgramWorldPosition origin,
            @Nullable ProgramDirection direction,
            @Nullable ProgramWorldPosition target,
            float power,
            boolean destroyBlocks,
            boolean destroyProjectiles
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private BeamPlan plan;

            @Override
            public void validate() {
                requireCasterReady(Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get());
                plan = requireBeamPlan(origin, direction, target, electronBeamLength(power));
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                var skill = Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get();
                requireCasterReady(skill);
                plan = requireBeamPlan(origin, direction, target, electronBeamLength(power));
                var cancel = scheduleBeam(
                        skill,
                        electronBeamCost(power),
                        plan.origin(),
                        plan.direction(),
                        plan.length(),
                        SingleHighSpeedElectronBeam.BASE_DAMAGE * damageScale(power),
                        SingleHighSpeedElectronBeam.MAX_HEALTH_DAMAGE_RATIO
                                * damageScale(power),
                        destroyBlocks && DestroyBlocksSetting.canDestroyBlocks(player, skill),
                        destroyProjectiles,
                        Skills.RADIATION_INTENSIFY.get().isEnabled(player),
                        electronBeamScale(power),
                        configuredBeamAttackDelayTicks(),
                        null, plan.projection()
                );
                return cancel::run;
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction fireMiningBeam(
            @Nullable ProgramWorldPosition origin,
            @Nullable ProgramDirection direction,
            @Nullable ProgramWorldPosition target,
            @Nullable ProgramBlockPosition legacyBlock,
            float power
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private MiningPlan plan;

            @Override
            public void validate() {
                requireCasterReady(Skills.MINING_BEAM.get());
                plan = requireMiningPlan(origin, direction, target, legacyBlock, miningBeamRange(power));
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                var skill = Skills.MINING_BEAM.get();
                requireCasterReady(skill);
                plan = requireMiningPlan(origin, direction, target, legacyBlock, miningBeamRange(power));
                var cancel = scheduleBeam(
                        skill,
                        miningBeamCost(power),
                        plan.origin(),
                        plan.direction(),
                        plan.length(),
                        0.0f,
                        0.0f,
                        true,
                        false,
                        false,
                        miningBeamScale(power),
                        configuredBeamAttackDelayTicks(),
                        null, plan.projection()
                );
                return cancel::run;
            }
        };
    }

    @Override
    public ProgramActionTransaction.ProgramAction atomicJet(
            Object entityReference,
            ProgramDirection direction,
            float power,
            boolean destroyBlocks
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            private Entity target;
            private Vec3 launchDirection;
            private @Nullable ProgramProjection activeProjection;

            @Override
            public void validate() {
                requireCasterReady(Skills.JET_STRIKE.get());
                activeProjection = entityReference instanceof ProgramProjection handle ? handle : null;
                if (activeProjection != null) {
                    target = activeProjection.requireEntity(player);
                } else if (entityReference instanceof Entity raw && raw.isAlive() && !raw.isRemoved()
                        && (raw.level() != targets.level() || !actionReach.contains(raw.position()))
                        && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                        && raw.level() instanceof net.minecraft.server.level.ServerLevel rawLevel) {
                    activeProjection = ProgramProjection.targetAny(player, rawLevel, raw.position(), raw);
                    if (activeProjection == null) throw ProgramProjection.unavailable();
                    target = raw;
                } else {
                    target = requireEntity(entityReference);
                }
                launchDirection = normalize(direction);
                if (!EntityMotionGuard.canApplyMotionFrom(player, target)) {
                    throw new IllegalArgumentException("Atomic Jet target rejected movement");
                }
                if (activeProjection != null) {
                    var recoilVelocity = target.getDeltaMovement().add(launchDirection.scale(-1.1));
                    if (!Double.isFinite(recoilVelocity.x) || !Double.isFinite(recoilVelocity.y)
                            || !Double.isFinite(recoilVelocity.z)
                            || !activeProjection.permitsMovement(player, target, target.position().add(recoilVelocity), true)) {
                        throw ProgramProjection.unavailable();
                    }
                }
            }

            @Override
            public ProgramActionTransaction.@NonNull Undo apply() {
                validate();
                var skill = Skills.JET_STRIKE.get();
                var previousMotion = target.getDeltaMovement();
                var origin = target.getBoundingBox().getCenter();
                var projection = activeProjection;
                var cancel = scheduleBeam(
                        skill,
                        ProgramPowerScale.cost(20.0f, power),
                        origin,
                        launchDirection,
                        MAX_ACTION_RANGE,
                        SingleHighSpeedElectronBeam.BASE_DAMAGE * damageScale(power),
                        0.0f,
                        destroyBlocks && DestroyBlocksSetting.canDestroyBlocks(player, skill),
                        false,
                        false,
                        electronBeamScale(power),
                        0,
                        target, projection
                );
                setVelocity(player, target, previousMotion.add(launchDirection.scale(-1.1)));
                if (target == player) {
                    AbilityCastPresentation.triggerPose(player, SkillCastPoseId.MELT_JET_DASH, 9);
                }
                return () -> {
                    cancel.run();
                    if (targets.sameUsableLevel(target) || projection != null
                            && target.level() == projection.level() && !target.isRemoved()) {
                        setVelocity(player, target, previousMotion);
                    }
                };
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

    private MiningPlan requireMiningPlan(
            @Nullable ProgramWorldPosition origin,
            @Nullable ProgramDirection direction,
            @Nullable ProgramWorldPosition target,
            @Nullable ProgramBlockPosition legacyTarget,
            double maximumRange
    ) {
        if (legacyTarget == null) {
            var plan = requireBeamPlan(origin, direction, target, maximumRange);
            if (!DestroyBlocksSetting.canDestroyBlocks(player, Skills.MINING_BEAM.get())) {
                throw new IllegalStateException("Mining Beam block destruction is disabled");
            }
            return new MiningPlan(plan.origin(), plan.direction(), plan.length(), plan.projection());
        }
        var targetBlock = legacyTarget;
        var projection = origin == null ? null : actionReach.projection(origin);
        var level = projection == null ? targets.level() : projection.level();
        if (!targetBlock.dimension().equals(level.dimension().identifier())) {
            throw new IllegalArgumentException("Mining target is in another dimension");
        }
        var position = new BlockPos(targetBlock.x(), targetBlock.y(), targetBlock.z());
        if (position.getY() < level.getMinY()
                || position.getY() >= level.getMaxY()
                || !level.hasChunkAt(position)) {
            throw new IllegalArgumentException("Mining target is outside loaded world bounds");
        }
        var state = level.getBlockState(position);
        if (state.isAir() || !LevelUtil.canBreakBlock(state, level, position,
                SkillTuning.miningLevel(level, Skills.MINING_BEAM.get()))) {
            throw new IllegalArgumentException("Mining target cannot be broken");
        }
        if (!DestroyBlocksSetting.canDestroyBlocks(player, Skills.MINING_BEAM.get())) {
            throw new IllegalStateException("Mining Beam block destruction is disabled");
        }
        if (!level.mayInteract(player, position)
                || player.blockActionRestricted(
                level, position, player.gameMode.getGameModeForPlayer())
                || state.getBlock() instanceof GameMasterBlock
                && !player.canUseGameMasterBlocks()) {
            throw new IllegalArgumentException("Mining target is protected");
        }
        var eye = projection == null ? requireBeamOrigin(origin) : projection.origin();
        var center = Vec3.atCenterOf(position);
        var offset = center.subtract(eye);
        var distance = offset.length();
        if (distance < 1.0e-6) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.BEAM_AIM_POINTS_COINCIDE, "block", null);
        }
        var canProject = org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player);
        var maxDistance = canProject ? 4095.0 : maximumRange;
        if (!Double.isFinite(distance) || distance > maxDistance) {
            throw new IllegalArgumentException("Mining target is outside program range");
        }
        if (projection == null && canProject && distance > maximumRange) {
            projection = ProgramProjection.requirePoint(player, new ProgramWorldPosition(
                    level.dimension().identifier(), eye.x, eye.y, eye.z));
        }
        return new MiningPlan(eye, offset.scale(1.0 / distance), distance, projection);
    }

    private BeamPlan requireBeamPlan(
            @Nullable ProgramWorldPosition requestedOrigin,
            @Nullable ProgramDirection requestedDirection,
            @Nullable ProgramWorldPosition requestedTarget,
            double length
    ) {
        var projection = requestedOrigin == null ? null : actionReach.projection(requestedOrigin);
        var origin = projection == null ? requireBeamOrigin(requestedOrigin) : projection.origin();
        var effectiveLength = length;
        Vec3 direction;
        if (requestedTarget != null) {
            var level = projection == null ? targets.level() : projection.level();
            if (!requestedTarget.dimension().equals(level.dimension().identifier()))
                throw new ProgramActionFailure(ProgramVmDiagnostic.VOLUME_CROSS_DIMENSION, "target_position", null);
            var target = new Vec3(requestedTarget.x(), requestedTarget.y(), requestedTarget.z());
            direction = target.subtract(origin);
            if (direction.lengthSqr() < 1.0e-12) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.BEAM_AIM_POINTS_COINCIDE, "target_position", null);
            }
            var distance = direction.length();
            if (distance > length) {
                if (!org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player) || distance > 4095.0) {
                    throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, "target_position", Double.toString(length));
                }
                effectiveLength = distance;
                if (projection == null) {
                    projection = ProgramProjection.requirePoint(player, new ProgramWorldPosition(
                            level.dimension().identifier(), origin.x, origin.y, origin.z));
                }
            }
        } else if (requestedDirection != null) {
            direction = new Vec3(
                    requestedDirection.x(), requestedDirection.y(), requestedDirection.z());
        } else {
            throw new IllegalArgumentException("Beam direction or target is required");
        }
        return new BeamPlan(origin, normalize(direction), effectiveLength, projection);
    }

    private Vec3 requireBeamOrigin(@Nullable ProgramWorldPosition requestedOrigin) {
        var origin = requestedOrigin == null
                ? player.getEyePosition()
                : targets.requireSameDimensionPosition(requestedOrigin);
        if (!actionReach.contains(origin)) {
            throw new IllegalArgumentException("Beam origin is outside program range");
        }
        return origin;
    }

    private Runnable scheduleBeam(
            Skill skill,
            float cost,
            Vec3 origin,
            Vec3 direction,
            double length,
            float baseDamage,
            float maximumHealthRatio,
            boolean destroysBlocks,
            boolean destroysProjectiles,
            boolean radiationEnabled,
            float scale,
            int attackDelayTicks,
            @Nullable Entity ignoredTarget, @Nullable ProgramProjection projection
    ) {
        var level = projection == null ? targets.level() : projection.level();
        var path = new LinearSegment(origin, origin.add(direction.scale(length)));
        if (projection != null && !ProgramBeamRuntime.loaded(projection, player, path))
            throw ProgramProjection.unavailable();
        var system = AbilitySystemServer.getSystem(player);
        if (!ProgramBeamRuntime.canSchedule(player)) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_BUSY, null);
        }
        charge(skill, cost);
        var pulse = new MeltdownerBeamActions.Pulse(
                skill,
                baseDamage,
                maximumHealthRatio,
                1.0f,
                system.getPlayerDamageMultiplier(player.getUUID()),
                true, radiationEnabled, destroysBlocks, destroysProjectiles,
                skill.getEffectiveProficiencyMilestone(player),
                ignoredTarget == null ? null : ignoredTarget.getUUID()
        );
        var cancel = ProgramBeamRuntime.schedule(level, player, path, pulse, scale, attackDelayTicks, projection);
        level.playSound(
                null,
                BlockPos.containing(origin),
                SoundEvents.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get(),
                SoundSource.PLAYERS,
                1.0f,
                1.0f
        );
        return cancel;
    }

    @Override
    public ProgramActionTransaction.ProgramAction destroyProjectile(Object reference) {
        return () -> {
            var skill = Skills.LIGHT_SHIELD.get();
            requireCasterReady(skill);
            var projection = reference instanceof ProgramProjection handle ? handle : null;
            Object ref;
            if (projection != null) {
                ref = projection.requireHostileProjectile(player);
            } else if (reference instanceof net.minecraft.world.entity.projectile.Projectile raw
                    && raw.isAlive() && !raw.isRemoved()
                    && (raw.level() != targets.level() || !actionReach.contains(raw.position()))
                    && org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                    && raw.level() instanceof net.minecraft.server.level.ServerLevel rawLevel) {
                projection = ProgramProjection.target(player, rawLevel, raw.position(), raw);
                if (projection == null) throw ProgramProjection.unavailable();
                ref = raw;
            } else {
                ref = reference;
            }
            if (!(ref instanceof net.minecraft.world.entity.projectile.Projectile projectile)
                    || projection == null && (!targets.sameUsableLevel(projectile) || !actionReach.contains(projectile.position()))
                    || projectile.getOwner() == player || !projectile.isAlive() || projectile.isRemoved()) {
                throw new IllegalArgumentException("Projectile cannot be dissolved");
            }
            charge(skill, skill.getCpCost(player));
            if (projection != null) {
                var world = (net.minecraft.server.level.ServerLevel) projectile.level();
                var end = projectile.position();
                projectile.discard();
                org.academy.internal.server.vfx.SkillVfxRuntime.emitBeamFlash(world, end.add(0, 1, 0), end);
            } else if (!org.academy.api.server.ability.meltdowner.MeltdownerProjectileEffects.dissolve(player, projectile, true)) {
                throw new IllegalStateException("Projectile was not dissolved");
            }
            return ProgramActionTransaction.Undo.NONE;
        };
    }

    private void requireCasterReady(Skill skill) {
        if (!player.isAlive()
                || player.hasDisconnected()
                || player.isSpectator()
                || !skill.isEnabled(player)) {
            throw new IllegalStateException("Required Meltdowner skill is unavailable");
        }
    }

    private void charge(Skill skill, float cost) {
        if (!AbilitySystemServer.getSystem(player).tryTimedOccupation(
                player, cost * costMultiplier, skill)) {
            throw new IllegalStateException("Insufficient CP for Meltdowner program action");
        }
    }

    private static Vec3 normalize(ProgramDirection direction) {
        Objects.requireNonNull(direction, "direction");
        var value = new Vec3(direction.x(), direction.y(), direction.z());
        if (!Double.isFinite(value.x)
                || !Double.isFinite(value.y)
                || !Double.isFinite(value.z)
                || value.lengthSqr() < 1.0e-12) {
            throw new IllegalArgumentException("Beam direction is invalid");
        }
        return value.normalize();
    }

    private static Vec3 normalize(Vec3 value) {
        if (value == null
                || !Double.isFinite(value.x)
                || !Double.isFinite(value.y)
                || !Double.isFinite(value.z)
                || value.lengthSqr() < 1.0e-12) {
            throw new IllegalArgumentException("Beam direction is invalid");
        }
        return value.normalize();
    }

    private Entity requireEntity(Object value) {
        if (!(value instanceof Entity entity) || !targets.sameUsableLevel(entity)) {
            throw new IllegalArgumentException("Atomic Jet entity target is invalid");
        }
        if (!actionReach.contains(entity.position())) {
            throw new IllegalArgumentException("Atomic Jet target is outside program range");
        }
        return entity;
    }

    private static void setVelocity(ServerPlayer controller, Entity entity, Vec3 velocity) {
        EntityMotionGuard.runWithMotionSource(
                controller, () -> entity.setDeltaMovement(velocity));
        entity.hurtMarked = true;
        entity.resetFallDistance();
        if (entity instanceof ServerPlayer targetPlayer) {
            targetPlayer.connection.send(new ClientboundSetEntityMotionPacket(targetPlayer));
        }
    }

    private double electronBeamLength(float power) {
        ProgramPowerScale.require(power);
        var skill = Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get();
        return skill.scaledRange(player, skill.getEffectiveProficiencyMilestone(player) >= 2 ? 60.0f : 50.0f);
    }

    private static float damageScale(float power) {
        return ProgramPowerScale.damageMultiplier(power);
    }

    private static float electronBeamCost(float power) {
        return ProgramPowerScale.cost(15.0f, power);
    }

    private static double miningBeamRange(float power) {
        return ProgramPowerScale.interpolate(power, 12.0, 28.0, 48.0);
    }

    private static float miningBeamCost(float power) {
        return ProgramPowerScale.cost(20.0f, power);
    }

    private static float electronBeamScale(float power) {
        ProgramPowerScale.require(power);
        return 1.0f;
    }

    private static float miningBeamScale(float power) {
        return ProgramPowerScale.interpolate(power, 0.75f, 1.0f, 1.25f);
    }

    private static float requireCostMultiplier(float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier <= 0.0f) {
            throw new IllegalArgumentException("Program cost multiplier must be positive");
        }
        return multiplier;
    }

    private int configuredBeamAttackDelayTicks() {
        var delay = SingleHighSpeedElectronBeam.getConfiguredAttackDelayTicks(player);
        if (Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()
                .getEffectiveProficiencyMilestone(player) >= 2) {
            delay = Math.max(0, Math.round(delay * 0.75f));
        }
        return delay;
    }

    private record BeamPlan(Vec3 origin, Vec3 direction, double length, @Nullable ProgramProjection projection) {
    }

    private record MiningPlan(Vec3 origin, Vec3 direction, double length, @Nullable ProgramProjection projection) {
    }
}
