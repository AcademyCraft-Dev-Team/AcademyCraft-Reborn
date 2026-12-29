package org.academy.api.server.ability.darkmatter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterLiquid;
import org.academy.api.server.ability.AbilityEffectPolicy;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.skills.lv4.DarkmatterCreation;
import org.academy.internal.common.ability.program.AbilityProgramManager;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** Shared placement and event entry points for shaped darkmatter blocks. */
public final class DarkmatterBlocks {
    private DarkmatterBlocks() {
    }

    public static boolean validProfile(DarkmatterBlockProfile profile) {
        if (profile.behavior().realShaping()) {
            var behavior = profile.behavior();
            if (behavior.template().isEmpty() || profile.gravity() || behavior.triggers() != 0
                    || behavior.packageName().isPresent() || behavior.effect() != DarkmatterBlockBehavior.Effect.NONE
                    || !behavior.passage().equals(DarkmatterBlockBehavior.AccessRule.NONE)
                    || !behavior.visibility().equals(DarkmatterBlockBehavior.AccessRule.ALL)
                    || behavior.funding() != DarkmatterBlockBehavior.Funding.CASTER) return false;
        }
        return profile.behavior().template().map(id -> DarkmatterConfigurableBlock.resolveTemplate(id).isPresent()).orElse(true);
    }

    /** Pushes an adjacent target away from a shaped block owned by the caster. */
    public static Optional<Runnable> thrustFromOwnedBlock(ServerPlayer caster, BlockPos origin, Entity target) {
        return thrustFromOwnedBlock(caster, origin, target, false);
    }

    public static Optional<Runnable> thrustFromOwnedBlock(ServerPlayer caster, BlockPos origin, Entity target, boolean precision) {
        return thrustFromOwnedBlock(caster, origin, target, precision, null);
    }

    public static Optional<Runnable> thrustFromOwnedBlock(ServerPlayer caster, BlockPos origin, Entity target, boolean precision,
            @Nullable ProgramProjection projection) {
        var level = projection == null ? caster.level() : projection.level();
        var center = Vec3.atCenterOf(origin);
        var displacement = target.getBoundingBox().getCenter().subtract(center);
        var skill = Skills.DARKMATTER_SHAPING.get();
        if (!level.getServer().isSameThread() || target.level() != level || !target.isAlive() || target.isSpectator()
                || !skill.isEnabled(caster) || !hasChunkAt(level, origin)
                || (projection != null ? !projection.requireBlock(caster).equals(origin)
                        || !ProgramProjection.loadedArea(level, target.getBoundingBox().inflate(2))
                        : precision ? (ProgramSpacePolicy.canProject(caster)
                                ? ProgramProjection.loaded(level, origin) == null
                                        || !level.mayInteract(caster, origin)
                                        || !ProgramProjection.loadedArea(level, target.getBoundingBox().inflate(2))
                                : !ProgramReach.action(caster,
                                        AcademyCraft.academy("darkmatter")).permitsStep(center, target.position()))
                        : caster.distanceToSqr(center) > 24 * 24)
                || displacement.lengthSqr() < 1.0e-6 || displacement.lengthSqr() > 9
                || !(level.getBlockEntity(origin) instanceof DarkmatterBlockEntity block)
                || !caster.getUUID().equals(block.owner())
                || target instanceof LivingEntity living && FriendlyFireSetting.shouldPrevent(caster, living)
                || !EntityMotionGuard.canApplyMotionFrom(caster, target)
                || !payEffect(caster, block.endpoint(), block.profile().behavior().funding(), 2)) {
            return Optional.empty();
        }
        var previous = target.getDeltaMovement();
        setThrustVelocity(caster, target, previous.add(displacement.normalize().scale(0.65)));
        return Optional.of(() -> {
            if (target.isAlive() && target.level() == level) setThrustVelocity(caster, target, previous);
        });
    }

    private static void setThrustVelocity(ServerPlayer caster, Entity target, Vec3 velocity) {
        EntityMotionGuard.runWithMotionSource(caster, () -> target.setDeltaMovement(velocity));
        target.hurtMarked = true;
    }

    public enum LiquidPlacement {
        PLACED, UNAVAILABLE, PROTECTED, OCCUPIED, EVAPORATES, INSUFFICIENT_MATTER
    }

    /** Places one source and publishes fluid updates only after protection and payment succeed. */
    public static LiquidPlacement placeLiquid(ServerPlayer owner, BlockPos pos, DarkmatterLiquid liquid,
                                               BooleanSupplier settle) {
        return placeLiquid(owner.level(), owner, pos, liquid, settle);
    }

    public static LiquidPlacement placeLiquid(ServerLevel level, ServerPlayer owner, BlockPos pos,
                                              DarkmatterLiquid liquid, BooleanSupplier settle) {
        if (!owner.isAlive() || owner.isSpectator() || !hasChunkAt(level, pos)
                || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
            return LiquidPlacement.UNAVAILABLE;
        }
        if (!owner.mayBuild() || !owner.mayInteract(level, pos) || !level.mayInteract(owner, pos)
                || AbilityEffectPolicy.blockDestruction(level) == AbilityEffectPolicy.Decision.DENY) {
            return LiquidPlacement.PROTECTED;
        }
        var previous = level.getBlockState(pos);
        if (!previous.isAir()) return LiquidPlacement.OCCUPIED;
        if (liquid == DarkmatterLiquid.WATER && level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, pos)) {
            return LiquidPlacement.EVAPORATES;
        }

        var fluid = liquid.fluid();
        var source = fluid.getSource(false).createLegacyBlock();
        var snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        int flags = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;
        if (!level.setBlock(pos, source, flags)) return LiquidPlacement.UNAVAILABLE;
        boolean paid = false;
        try {
            if (NeoForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(snapshot, previous, owner)).isCanceled()) {
                return LiquidPlacement.PROTECTED;
            }
            if (level.getBlockState(pos) != source) return LiquidPlacement.OCCUPIED;
            paid = settle.getAsBoolean();
            if (!paid) return LiquidPlacement.INSUFFICIENT_MATTER;
        } finally {
            if (!paid && level.getBlockState(pos) == source) level.setBlock(pos, previous, flags);
        }
        level.sendBlockUpdated(pos, previous, source, Block.UPDATE_CLIENTS);
        level.updateNeighborsAt(pos, source.getBlock());
        level.scheduleTick(pos, fluid, fluid.getTickDelay(level));
        level.gameEvent(owner, GameEvent.FLUID_PLACE, pos);
        return LiquidPlacement.PLACED;
    }

    public static boolean canPlace(ServerPlayer owner, BlockPos pos, DarkmatterBlockProfile profile) {
        return canPlace(owner.level(), owner, pos, profile);
    }

    private static boolean canPlace(ServerLevel level, ServerPlayer owner, BlockPos pos, DarkmatterBlockProfile profile) {
        return owner.isAlive() && !owner.isSpectator() && owner.mayBuild() && hasChunkAt(level, pos)
                && level.getWorldBorder().isWithinBounds(pos) && !level.isOutsideBuildHeight(pos)
                && owner.mayInteract(level, pos) && level.mayInteract(owner, pos)
                && level.getBlockState(pos).isAir() && validProfile(profile)
                && level.isUnobstructed(Blocks.DARKMATTER_BLOCK.get().defaultBlockState(), pos,
                CollisionContext.empty());
    }

    /**
     * Places one block. Callers supply their own skill eligibility and costs.
     * @return whether placement and initialization succeeded
     */
    public static boolean place(ServerPlayer owner, BlockPos pos, DarkmatterBlockProfile profile) {
        return place(owner, pos, profile, () -> true);
    }

    public static boolean place(ServerPlayer owner, BlockPos pos, DarkmatterBlockProfile profile,
                                BooleanSupplier settle) {
        return place(owner.level(), owner, pos, profile, settle);
    }

    public static boolean place(ServerLevel level, ServerPlayer owner, BlockPos pos, DarkmatterBlockProfile profile,
                                BooleanSupplier settle) {
        if (profile.behavior().realShaping()) return RealShaping.placeAt(level, owner, pos, Direction.UP, profile, settle);
        if (!canPlace(level, owner, pos, profile)
                || AbilityEffectPolicy.blockDestruction(level) == AbilityEffectPolicy.Decision.DENY) return false;
        var snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        var state = Blocks.DARKMATTER_BLOCK.get().stateForProfile(profile, level, pos);
        if (!level.setBlock(pos, state, Block.UPDATE_CLIENTS)) return false;
        boolean paid = false;
        try {
            if (NeoForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(snapshot, snapshot.getState(), owner)).isCanceled()
                    || level.getBlockState(pos) != state || !(level.getBlockEntity(pos) instanceof DarkmatterBlockEntity)
                    || !settle.getAsBoolean()) return false;
            paid = true;
        } finally {
            if (!paid && level.getBlockState(pos) == state) level.setBlock(pos, snapshot.getState(), Block.UPDATE_CLIENTS);
        }
        if (initialize(level, pos, owner.getUUID(), profile, owner)) return true;
        level.removeBlock(pos, false);
        return false;
    }

    public static boolean initialize(ServerLevel level, BlockPos pos, @Nullable UUID owner,
                                     DarkmatterBlockProfile profile, @Nullable Entity actor) {
        if (!(level.getBlockEntity(pos) instanceof DarkmatterBlockEntity block) || !validProfile(profile)) return false;
        block.initialize(profile, owner);
        DarkmatterEntanglement.onBlockPlaced(level, block);
        var state = block.getBlockState();
        level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        if (profile.behavior().listensTo(DarkmatterBlockBehavior.Trigger.DELAY)) {
            block.setDelayUntil(level.getGameTime() + profile.behavior().delayTicks());
        }
        fire(level, pos, block, DarkmatterBlockBehavior.Trigger.PLACE, actor, null);
        if (block.powerChanged(level.hasNeighborSignal(pos)) && level.hasNeighborSignal(pos)) {
            fire(level, pos, block, DarkmatterBlockBehavior.Trigger.REDSTONE, actor, null);
        }
        return true;
    }

    public static void fire(ServerLevel level, BlockPos pos, DarkmatterBlockEntity block,
                            DarkmatterBlockBehavior.Trigger trigger, @Nullable Entity actor, @Nullable Entity hit) {
        fire(level, pos, block.owner(), block.endpoint(), block.profile().behavior(), trigger, actor, hit);
    }

    public static void fire(ServerLevel level, BlockPos pos, @Nullable UUID owner, @Nullable UUID endpoint,
                            DarkmatterBlockBehavior behavior,
                            DarkmatterBlockBehavior.Trigger trigger, @Nullable Entity actor, @Nullable Entity hit) {
        if (owner == null || !behavior.listensTo(trigger) || !hasChunkAt(level, pos)) return;
        var caster = level.getServer().getPlayerList().getPlayer(owner);
        if (caster == null || caster.level() != level || !caster.isAlive() || caster.isSpectator()
                || !level.mayInteract(caster, pos) || !caster.mayInteract(level, pos)) return;
        var snapshot = new Event(level.dimension().identifier(), pos.immutable(), behavior.range(), trigger,
                actor == null ? null : actor.getUUID(), hit == null ? null : hit.getUUID(), endpoint);
        behavior.packageName().ifPresent(name -> AbilityProgramManager.executeDarkmatterEvent(caster, name, snapshot));
        if (behavior.effect() != DarkmatterBlockBehavior.Effect.NONE && caster.mayBuild()
                && Skills.DARKMATTER_SHAPING.get().isEnabled(caster)
                && AbilityProgramManager.admitBlockEffect(caster, level.getGameTime())) {
            applyEffect(level, caster, pos, endpoint, behavior);
        }
    }

    private static void applyEffect(ServerLevel level, ServerPlayer owner, BlockPos origin,
                                    @Nullable UUID endpoint, DarkmatterBlockBehavior behavior) {
        var effect = behavior.effect();
        if (effect == DarkmatterBlockBehavior.Effect.REDSTONE_BLOCK) {
            if (level.getBlockEntity(origin) instanceof DarkmatterBlockEntity block
                    && payEffect(owner, endpoint, behavior.funding(), 1)) {
                block.setSignalUntil(level.getGameTime() + 20);
                if (block.updateSignal(level.getGameTime())) level.updateNeighborsAt(origin, block.getBlockState().getBlock());
            }
            return;
        }
        var position = origin.above();
        if (!hasChunkAt(level, position) || !level.getWorldBorder().isWithinBounds(position)
                || !level.getBlockState(position).isAir() || !level.mayInteract(owner, position)
                || !owner.mayInteract(level, position)) return;
        var center = Vec3.atBottomCenterOf(position);
        switch (effect) {
            case TNT -> {
                if (DestroyBlocksSetting.canDestroyBlocks(owner)
                        && payEffect(owner, endpoint, behavior.funding(), 8)) {
                    level.addFreshEntity(new PrimedTnt(level, center.x, center.y, center.z, owner));
                }
            }
            case DRIPSTONE, ANVIL -> {
                var state = effect == DarkmatterBlockBehavior.Effect.ANVIL
                        ? net.minecraft.world.level.block.Blocks.ANVIL.defaultBlockState()
                        : net.minecraft.world.level.block.Blocks.POINTED_DRIPSTONE.defaultBlockState()
                        .setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN);
                if (!payEffect(owner, endpoint, behavior.funding(), 3)) return;
                var entity = FallingBlockEntity.fall(level, position, state);
                entity.dropItem = false;
                entity.setHurtsEntities(2.0f, 40);
            }
            case FRACTAL -> DarkmatterCreation.Server.tryProgramCreate(owner, center, 16,
                    matter -> payEffect(owner, endpoint, behavior.funding(), matter));
            default -> {
            }
        }
    }

    private static boolean payEffect(ServerPlayer caster, @Nullable UUID endpoint,
                                     DarkmatterBlockBehavior.Funding funding, float matter) {
        var skill = Skills.DARKMATTER_SHAPING.get();
        var resources = AbilitySystemServer.getSystem(caster).getDarkmatterResourceManager();
        if (funding == DarkmatterBlockBehavior.Funding.CASTER) {
            return resources.consume(caster, matter, skill, skill.getIterationTicks(caster));
        }
        return DarkmatterEntanglement.settle(caster, endpoint, 0, matter, true,
                missing -> missing.mp() == 0 || funding == DarkmatterBlockBehavior.Funding.ENDPOINT_THEN_CASTER
                        && resources.consume(caster, (float) missing.mp(), skill, skill.getIterationTicks(caster)));
    }

    /** Immutable world reference preserved when the triggering block has already been removed. */
    public record Event(Identifier dimension, BlockPos position, int range,
                        DarkmatterBlockBehavior.Trigger trigger, @Nullable UUID actor, @Nullable UUID hit,
                        @Nullable UUID endpoint) {
        public boolean contains(Entity entity) {
            return entity.level().dimension().identifier().equals(dimension)
                    && position.closerToCenterThan(entity.position(), range + 1.0e-6);
        }
    }
}
