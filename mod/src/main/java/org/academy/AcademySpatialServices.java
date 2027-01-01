package org.academy;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.event.OwnedProjectileLaunchEvent;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects;
import org.academy.api.server.ability.accelerator.VectorTimeEffects;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.spatial.BlockSpatialTransfers;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.common.ability.accelerator.space.VectorSpaceRuntime;
import org.academy.internal.common.ability.program.CheckedProgramTarget;
import org.academy.internal.common.ability.program.OwnedProjectileLaunches;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.ability.spatial.BlockTransferRuntime;
import org.academy.internal.common.ability.spatial.SingleEntityTransfer;
import org.academy.internal.common.ability.spatial.SpatialTransferRuntime;
import org.academy.internal.server.time.VectorTimeRuntime;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class AcademySpatialServices {
    private AcademySpatialServices() {
    }

    public static VectorSpaceEffects.Translation previewTranslation(AbilityActorContext actor, LivingEntity target, Vec3 offset,
                                                                    Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, target, offset, allowed, false);
    }

    public static VectorSpaceEffects.Translation translate(AbilityActorContext actor, LivingEntity target, Vec3 offset,
                                                           Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, target, offset, allowed, true);
    }

    public static VectorSpaceEffects.Translation previewTranslation(AbilityActorContext actor, BlockPos source, Vec3 offset,
                                                                    Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, source, offset, allowed, false);
    }

    public static VectorSpaceEffects.Translation translate(AbilityActorContext actor, BlockPos source, Vec3 offset,
                                                           Predicate<Vec3> allowed) {
        return VectorSpaceRuntime.translation(actor, source, offset, allowed, true);
    }

    public static AutoCloseable watch(LivingEntity observer, LivingEntity subject, Consumer<VectorSpaceEffects.Displacement> listener) {
        return VectorSpaceRuntime.watch(observer, subject, listener);
    }

    public static AutoCloseable watchBlock(LivingEntity observer, BlockPos source, Consumer<VectorSpaceEffects.Displacement> listener) {
        return VectorSpaceRuntime.watchBlock(observer, source, listener);
    }

    public static boolean copy(AbilityActorContext actor, VectorSpaceEffects.Displacement sample) {
        return VectorSpaceRuntime.copy(actor, sample);
    }

    public static boolean copyBlock(AbilityActorContext actor, VectorSpaceEffects.Displacement sample, BlockPos source,
                                    Predicate<BlockPos> allowed) {
        return VectorSpaceRuntime.copyBlock(actor, sample, source, allowed);
    }

    public static boolean ownedProjectile(LivingEntity owner, Projectile shot) {
        return VectorSpaceRuntime.ownedProjectile(owner, shot);
    }

    public static Optional<Projectile> latestOwnedProjectile(LivingEntity owner) {
        return OwnedProjectileLaunches.latest(owner);
    }

    public static VectorSpaceEffects.ProjectileMove previewProjectile(AbilityActorContext actor, Projectile shot,
                                                                      @Nullable Vec3 exit, @Nullable Vec3 direction) {
        return VectorSpaceRuntime.projectile(actor, shot, exit, direction, false);
    }

    public static VectorSpaceEffects.ProjectileMove moveProjectile(AbilityActorContext actor, Projectile shot,
                                                                   @Nullable Vec3 exit, @Nullable Vec3 direction) {
        return VectorSpaceRuntime.projectile(actor, shot, exit, direction, true);
    }

    public static AbilityExecutionHandle bend(AbilityActorContext actor, Vec3 point, Vec3 direction,
                                              Consumer<Projectile> onSuccess) {
        return VectorSpaceRuntime.bend(actor, point, VectorSpaceEffects.unit(direction), onSuccess);
    }

    public static AbilityExecutionHandle relay(AbilityActorContext actor, Vec3 entry, Vec3 incoming,
                                               Vec3 exit, Vec3 outgoing, Consumer<Projectile> onSuccess) {
        return VectorSpaceRuntime.relay(actor, entry, VectorSpaceEffects.unit(incoming), exit, VectorSpaceEffects.unit(outgoing), onSuccess);
    }

    public static boolean canApplyLocalRate(AbilityActorContext actor, Entity target, double scale, int ticks) {
        return VectorTimeRuntime.canApplyLocalRate(actor, target, scale, ticks);
    }

    public static AbilityExecutionHandle applyLocalRate(AbilityActorContext actor, Entity target, double scale, int ticks) {
        return VectorTimeRuntime.rate(actor, target, scale, ticks);
    }

    public static boolean canStasis(AbilityActorContext actor, Vec3 center, int ticks) {
        return VectorTimeRuntime.canStasis(actor, center, ticks);
    }

    public static AbilityExecutionHandle stasis(AbilityActorContext actor, Vec3 center, int ticks) {
        return VectorTimeRuntime.stasis(actor, center, ticks);
    }

    public static boolean ownsStasis(AbilityExecutionHandle handle, Entity target) {
        return VectorTimeRuntime.ownsStasis(handle, target);
    }

    public static VectorTimeEffects.Recording recordMotion(AbilityActorContext actor, LivingEntity target, boolean redirect) {
        return VectorTimeRuntime.record(actor, target, redirect);
    }

    public static void registerAdapter(Identifier id, BlockSpatialTransfers.Adapter adapter) {
        BlockTransferRuntime.register(id, adapter);
    }

    public static BlockSpatialTransfers.Result prepare(LivingEntity actor, BlockSpatialTransfers.Request request, BiPredicate<ServerLevel, BlockPos> permission) {
        return BlockTransferRuntime.prepare(actor, request, permission);
    }

    public static BlockSpatialTransfers.Result prepareTranslation(LivingEntity actor, BlockPos source, BlockPos offset,
                                                                  BiPredicate<ServerLevel, BlockPos> permission) {
        return BlockTransferRuntime.prepareTranslation(actor, source, offset, permission);
    }

    public static BlockSpatialTransfers.Result commit(LivingEntity actor, UUID plan, BiPredicate<ServerLevel, BlockPos> permission) {
        return BlockTransferRuntime.commit(actor, plan, permission);
    }

    public static BlockSpatialTransfers.Result relocate(LivingEntity actor, UUID plan, BlockPos anchor, BiPredicate<ServerLevel, BlockPos> permission) {
        return BlockTransferRuntime.relocate(actor, plan, anchor, permission);
    }

    public static void cancel(LivingEntity actor, UUID plan) {
        BlockTransferRuntime.cancel(actor, plan);
    }

    public static EntitySpatialTransfers.Result transfer(LivingEntity caster, EntitySpatialTransfers.Target target, EntitySpatialTransfers.Address destination, EntitySpatialTransfers.Admission admission) {
        return SingleEntityTransfer.transfer(caster, target, destination, admission);
    }

    public static SpatialTransferOperations.@Nullable Handle prepare(LivingEntity caster, SpatialTransferOperations.Request request, SpatialTransferOperations.Authority authority) {
        return SpatialTransferRuntime.prepare(caster, request, authority);
    }

    public static SpatialTransferOperations.@Nullable Handle current(LivingEntity caster) {
        return SpatialTransferRuntime.current(caster);
    }

    public static int suppressedTargets(ServerPlayer player) {
        return ProgramDamage.suppressedTargets(player);
    }

    public static boolean isCurrent(OwnedProjectileLaunchEvent event) {
        return OwnedProjectileLaunches.isCurrent(event);
    }

    public static @Nullable PrecisionTarget target(Entity actor) {
        return CheckedProgramTarget.current(actor);
    }

    public static void release(ServerPlayer player) {
        ProgramDamage.release(player);
    }
}
