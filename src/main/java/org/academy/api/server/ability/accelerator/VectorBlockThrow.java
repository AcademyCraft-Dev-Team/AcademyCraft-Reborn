package org.academy.api.server.ability.accelerator;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import org.academy.AcademyCraft;
import org.academy.api.common.util.LevelUtil;
import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.api.common.structure.upgrade.StructureDamages;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.api.common.structure.upgrade.StructurePathDamage;
import org.academy.api.server.ability.program.PrecisionOperationAreas;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.movement.VectorDeliveryBody;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** A guided physical block. The owning action ticks it to completion or closes it on cancellation. */
public final class VectorBlockThrow implements AutoCloseable {
    public static final double RANGE = 24;
    private static final double SPEED = 1.25;
    private static final double HALF_BLOCK = 0.499;
    private static final int MAX_FLIGHT_TICKS = 80;
    private static final int MAX_PROJECTED_FLIGHT_TICKS = 1200;
    public static final double MAX_PROJECTED_RANGE = (MAX_PROJECTED_FLIGHT_TICKS - 40) * SPEED;
    private final ServerPlayer player;
    private final ServerLevel level;
    private final VectorDeliveryBody body;
    private final ItemStack reserved;
    private final boolean consumed;
    private final Vec3 aim;
    private final boolean directional;
    private final boolean damage;
    private final boolean breakBlocks;
    private final int maxFlightTicks;
    private final Set<UUID> hitEntities = new HashSet<>();
    private Vec3 center;
    private int flightTicks;
    private int stalledTicks;
    private boolean retired;
    private State state = State.FLYING;

    private VectorBlockThrow(ServerPlayer player, VectorDeliveryBody body, ItemStack reserved, boolean consumed,
                             Vec3 origin, Vec3 aim, boolean directional, boolean damage, boolean breakBlocks,
                             int maxFlightTicks) {
        this.player = player;
        this.level = player.level();
        this.body = body;
        this.reserved = reserved;
        this.consumed = consumed;
        this.center = origin;
        this.aim = aim;
        this.directional = directional;
        this.damage = damage;
        this.breakBlocks = breakBlocks;
        this.maxFlightTicks = maxFlightTicks;
    }

    public static Vec3 origin(ServerPlayer player) {
        return player.getEyePosition();
    }

    public static boolean canTarget(ServerPlayer player, BlockPos target, boolean directional) {
        var level = player.level();
        return available(level, target) && (directional || canModify(player, target)
                && (level.getBlockState(target).isAir() || canBreak(player, target)));
    }

    public static boolean canPlace(ServerPlayer player, BlockPos destination) {
        return canTarget(player, destination, false);
    }

    public static VectorBlockThrow launch(ServerPlayer player, BlockPos destination, boolean damage, boolean breakBlocks) {
        return launch(player, Vec3.atCenterOf(destination), false, damage, breakBlocks);
    }

    public static VectorBlockThrow launch(ServerPlayer player, Vec3 target, boolean directional, boolean damage, boolean breakBlocks) {
        return launch(player, target, directional, damage, breakBlocks, RANGE);
    }

    public static double precisionRange(ServerPlayer player) {
        if (ProgramSpacePolicy.canProject(player)) {
            return Double.POSITIVE_INFINITY;
        }
        return PrecisionOperationAreas.playerRadius(player,
                AcademyCraft.academy("accelerator"),
                PrecisionOperationAreas.Use.ACTION);
    }

    public static VectorBlockThrow launchPrecision(ServerPlayer player, Vec3 target, boolean directional, boolean damage, boolean breakBlocks) {
        return launch(player, target, directional, damage, breakBlocks, precisionRange(player));
    }

    private static VectorBlockThrow launch(ServerPlayer player, Vec3 target, boolean directional, boolean damage,
                                           boolean breakBlocks, double range) {
        var origin = origin(player);
        var slot = player.getMainHandItem();
        var destination = BlockPos.containing(target);
        var withinRange = Double.isFinite(range)
                ? origin.distanceToSqr(target) <= range * range + 1E-8
                : origin.distanceToSqr(target) <= MAX_PROJECTED_RANGE * MAX_PROJECTED_RANGE + 1E-8
                        && player.level().mayInteract(player, destination);
        if (!(slot.getItem() instanceof BlockItem item) || !player.isAlive() || !player.mayBuild()
                || !withinRange
                || !canTarget(player, destination, directional)) throw new IllegalArgumentException("Invalid vector block launch");
        var reserved = slot.copyWithCount(1);
        var block = reserved.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY)
                .apply(item.getBlock().defaultBlockState());
        var body = VectorDeliveryBody.spawn(player.level(), origin, block);
        var consumed = !player.isCreative();
        if (consumed) {
            slot.shrink(1);
            player.getInventory().setChanged();
        }
        var finalAim = directional ? target : Vec3.atCenterOf(destination);
        var flightLimit = Double.isFinite(range)
                ? MAX_FLIGHT_TICKS
                : Math.clamp((int) Math.ceil(origin.distanceTo(finalAim) / SPEED) + 40,
                        MAX_FLIGHT_TICKS, MAX_PROJECTED_FLIGHT_TICKS);
        return new VectorBlockThrow(player, body, reserved, consumed, origin, finalAim,
                directional, damage, breakBlocks, flightLimit);
    }

    public State tick() {
        if (state != State.FLYING) return state;
        if (player.level() != level || !player.isAlive() || player.hasDisconnected() || !player.mayBuild()) {
            close();
            return state;
        }
        var observed = body.center().orElse(null);
        if (observed == null || ++flightTicks > maxFlightTicks) {
            close();
            return state;
        }
        if (damage) hitAlongPath(center, observed);
        stalledTicks = center.distanceToSqr(observed) < 1E-4 ? stalledTicks + 1 : 0;
        center = observed;
        var delta = aim.subtract(center);
        double length = delta.length();
        if (length < 0.14 && BlockPos.containing(center).equals(BlockPos.containing(aim))) {
            place(BlockPos.containing(aim), !directional);
            return state;
        }
        var to = length <= SPEED ? aim : center.add(delta.scale(SPEED / length));
        if (!available(level, BlockPos.containing(to))) {
            close();
            return state;
        }
        if (length > 1E-8) {
            var path = sweep(to, breakBlocks && mayBreak(player));
            if (path.status() != StructureOperation.Status.COMPLETED) {
                close();
                return state;
            }
            if (path.obstruction().isPresent() || path.distance() + 1E-6 < center.distanceTo(to)) {
                double travel = Math.max(0, path.distance() - 0.025);
                if (travel < 0.08 || stalledTicks >= 5) {
                    if (directional) place(BlockPos.containing(center), false);
                    else close();
                    return state;
                }
                to = center.add(delta.normalize().scale(travel));
            }
        }
        if (stalledTicks >= 5 || !body.steer(to.subtract(center))) close();
        return state;
    }

    private StructurePathDamage.Result sweep(Vec3 to, boolean destroy) {
        var authority = new StructureDamage.ActiveActor(new StructureOperation.ActorContext(level, player));
        var box = new AABB(0, 0, 0, 1, 1, 1).deflate(0.001);
        var sweep = new StructurePathDamage.Sweep(List.of(box), VectorDeliveryBody.pose(center), VectorDeliveryBody.pose(to));
        var request = new StructurePathDamage.Request(center, to, (float) HALF_BLOCK, Integer.MAX_VALUE,
                StructureDamage.DropPolicy.EXISTING_SKILL_RULES, true, true, !destroy, false, false, null,
                StructureDamage.Targets.excluding(body.reference()), Optional.of(sweep));
        var service = StructureDamages.service();
        return destroy ? service.path(authority, request)
                : service.path(authority, request, (block, view, pos, distance) -> false);
    }

    private static boolean available(ServerLevel level, BlockPos pos) {
        return level.isInWorldBounds(pos) && hasChunkAt(level, pos) && level.getWorldBorder().isWithinBounds(pos)
                && !StructureBackendRouter.privateBlockPosition(level, pos);
    }

    private static boolean canModify(ServerPlayer player, BlockPos pos) {
        var level = player.level();
        return player.mayBuild() && level.mayInteract(player, pos)
                && !player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer());
    }

    private static boolean mayBreak(ServerPlayer player) {
        return DestroyBlocksSetting.canDestroyBlocks(player, Skills.KINETIC_ENERGY_APPLIED.get());
    }

    private static boolean canBreak(ServerPlayer player, BlockPos pos) {
        return mayBreak(player) && player.level().getBlockState(pos).getDestroySpeed(player.level(), pos) >= 0;
    }

    private void place(BlockPos pos, boolean replace) {
        if (!available(level, pos) || !canModify(player, pos)) {
            close();
            return;
        }
        if (!body.retire()) {
            state = State.FAILED;
            return;
        }
        retired = true;
        var existing = level.getBlockState(pos);
        if (!existing.isAir() && (!replace || !canBreak(player, pos)
                || !LevelUtil.canAbilityBreak(level, pos, existing, player)
                || level.getBlockState(pos) != existing || !level.destroyBlock(pos, true, player))) {
            close();
            return;
        }
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var context = new DeliveryPlacement(player, reserved.copy(), hit);
        if (context.getClickedPos().equals(pos) && CommonHooks.onPlaceItemIntoWorld(context).consumesAction()) {
            state = State.PLACED;
        } else close();
    }

    /** Only a materializing block may place through an entity; vanilla still validates support and item data. */
    public static final class DeliveryPlacement extends BlockPlaceContext {
        private DeliveryPlacement(ServerPlayer player, ItemStack stack, BlockHitResult hit) {
            super(player.level(), player, InteractionHand.MAIN_HAND, stack, hit);
        }
    }

    private void hitAlongPath(Vec3 from, Vec3 to) {
        var candidates = level.getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(HALF_BLOCK),
                entity -> entity != player && entity.isAlive() && !entity.isSpectator());
        for (var entity : candidates) {
            var bounds = entity.getBoundingBox().inflate(HALF_BLOCK);
            if ((bounds.contains(from) || bounds.clip(from, to).isPresent()) && hitEntities.add(entity.getUUID())) {
                SkillDamageUtil.apply(player, entity, Skills.KINETIC_ENERGY_APPLIED.get(), DamageTypes.VEC, 4);
            }
        }
    }

    @Override
    public void close() {
        if (state != State.FLYING) return;
        state = State.FAILED;
        if ((retired || body.retire()) && consumed) {
            var remainder = reserved.copy();
            if (player.level() == level && player.isAlive() && !player.hasDisconnected()) player.getInventory().add(remainder);
            if (!remainder.isEmpty()) Block.popResource(level, BlockPos.containing(center), remainder);
        }
    }

    public enum State { FLYING, PLACED, FAILED }
}
