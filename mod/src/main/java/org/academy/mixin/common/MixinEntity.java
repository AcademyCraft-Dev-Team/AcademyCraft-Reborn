package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.SurvivalDefenseAspect;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.structure.space.NativeStructureDimensions;
import org.academy.internal.common.sublevel.SubLevelContactResolver;
import org.academy.internal.server.damage.DefenseFeedbackSuppression;
import org.academy.internal.server.entity.SurvivalDefense;
import org.academy.internal.server.team.TeamRelations;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.academy.internal.server.world.level.storage.UnavailablePlayerItems;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(Entity.class)
public abstract class MixinEntity {
    @Inject(method = "load", at = @At("HEAD"))
    private void academy$preserveUnavailableItems(CompoundTag tag, CallbackInfo ignoredCi) {
        if ((Object) this instanceof ServerPlayer) UnavailablePlayerItems.reconcile(tag);
    }

    @Inject(method = "move", at = @At("HEAD"), cancellable = true)
    private void academy$guardMovement(MoverType ignoredMoverType, Vec3 movement, CallbackInfo ci) {
        var entity = Entity.class.cast(this);
        if (EntityMotionGuard.shouldBlockMovement(entity, movement) || TemporalEntityTracking.blockMotion(entity)) ci.cancel();
    }

    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true)
    private Vec3 academy$clipTemporalNoPhysicsMotion(Vec3 movement) {
        var entity = Entity.class.cast(this);
        return entity.noPhysics ? TemporalEntityTracking.clipMotion(entity, movement) : movement;
    }

    @Inject(method = "move", at = @At("RETURN"))
    private void academy$captureTemporalBoundary(MoverType ignoredMoverType, Vec3 ignoredMovement, CallbackInfo ignoredCi) {
        TemporalEntityTracking.afterMove(Entity.class.cast(this));
    }

    @ModifyReturnValue(method = "collide", at = @At("RETURN"))
    private Vec3 academy$resolveSubLevelContacts(Vec3 resolved, Vec3 movement) {
        var entity = Entity.class.cast(this);
        return entity.level() == null ? resolved : TemporalEntityTracking.clipMotion(entity,
                SubLevelContactResolver.resolveMovement(entity, movement, resolved));
    }

    @Inject(
            method = "setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardVelocityVector(Vec3 velocity, CallbackInfo ci) {
        var entity = Entity.class.cast(this);
        if (EntityMotionGuard.shouldBlockVelocity(entity)
                || Vec3.ZERO.equals(velocity) && EntityMotionGuard.externalReset(entity)) ci.cancel();
    }

    @Inject(method = "setDeltaMovement(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardVelocityComponents(double x, double y, double z, CallbackInfo ci) {
        var entity = Entity.class.cast(this);
        if (EntityMotionGuard.shouldBlockVelocity(entity)
                || x == 0 && y == 0 && z == 0 && EntityMotionGuard.externalReset(entity)) ci.cancel();
    }

    @Inject(method = "addDeltaMovement", at = @At("HEAD"), cancellable = true)
    private void academy$guardAddedVelocity(Vec3 ignoredVelocity, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockVelocity(Entity.class.cast(this))) ci.cancel();
    }

    @Inject(method = "lerpMotion", at = @At("HEAD"), cancellable = true)
    private void academy$guardInterpolatedVelocity(double ignoredX, double ignoredY, double ignoredZ, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockVelocity(Entity.class.cast(this))) ci.cancel();
    }

    @Inject(method = "setPos(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardSetPosition(double x, double y, double z, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockPositionSnap(
                Entity.class.cast(this), new Vec3(x, y, z))) ci.cancel();
    }

    @Inject(
            method = "setPos(Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardSetVectorPosition(Vec3 position, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockPositionSnap(Entity.class.cast(this), position)) ci.cancel();
    }

    @Inject(method = "setPosRaw(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardRawPosition(double x, double y, double z, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockPositionSnap(
                Entity.class.cast(this), new Vec3(x, y, z))) ci.cancel();
    }

    @Inject(method = "moveTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardPositionSnap(double x, double y, double z, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockPositionSnap(
                Entity.class.cast(this), new Vec3(x, y, z))) ci.cancel();
    }

    @Inject(
            method = "moveTo(Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardVectorPositionSnap(Vec3 position, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockPositionSnap(Entity.class.cast(this), position)) ci.cancel();
    }

    @Inject(
            method = "moveTo(Lnet/minecraft/core/BlockPos;FF)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardBlockPositionSnap(
            BlockPos position, float ignoredYRot, float ignoredXRot, CallbackInfo ci
    ) {
        if (EntityMotionGuard.shouldBlockPositionSnap(
                Entity.class.cast(this), Vec3.atBottomCenterOf(position))) ci.cancel();
    }

    @Inject(
            method = "moveTo(Lnet/minecraft/world/phys/Vec3;FF)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardVectorPositionAndRotationSnap(
            Vec3 position, float ignoredYRot, float ignoredXRot, CallbackInfo ci
    ) {
        if (EntityMotionGuard.shouldBlockPositionSnap(Entity.class.cast(this), position)) ci.cancel();
    }

    @Inject(method = "moveTo(DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardPositionAndRotationSnap(
            double x, double y, double z, float ignoredYRot, float ignoredXRot, CallbackInfo ci
    ) {
        if (EntityMotionGuard.shouldBlockPositionSnap(
                Entity.class.cast(this), new Vec3(x, y, z))) ci.cancel();
    }

    @Inject(method = "absMoveTo(DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardAbsolutePositionAndRotation(
            double x, double y, double z, float ignoredYRot, float ignoredXRot, CallbackInfo ci
    ) {
        if (EntityMotionGuard.shouldBlockPositionSnap(
                Entity.class.cast(this), new Vec3(x, y, z))) ci.cancel();
    }

    @Inject(method = "absMoveTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardAbsolutePosition(double x, double y, double z, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockPositionSnap(
                Entity.class.cast(this), new Vec3(x, y, z))) ci.cancel();
    }

    @Inject(method = "changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"), cancellable = true)
    private void academy$guardTeleportTransition(
            DimensionTransition ignoredTransition,
            CallbackInfoReturnable<@Nullable Entity> cir
    ) {
        if (EntityMotionGuard.shouldBlockTeleport(Entity.class.cast(this))) cir.setReturnValue(null);
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardSimpleTeleport(double x, double y, double z, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockTeleport(
                Entity.class.cast(this), new Vec3(x, y, z))) ci.cancel();
    }

    @Inject(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardLevelTeleport(
            ServerLevel level,
            double x,
            double y,
            double z,
            Set<RelativeMovement> ignoredRelatives,
            float ignoredYRot,
            float ignoredXRot,
            CallbackInfoReturnable<Boolean> cir
    ) {
        var entity = Entity.class.cast(this);
        if (NativeStructureDimensions.blocksTravel(entity.level(), level)
                || EntityMotionGuard.shouldBlockTeleport(entity, new Vec3(x, y, z))) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "teleportRelative", at = @At("HEAD"), cancellable = true)
    private void academy$guardRelativeTeleport(double x, double y, double z, CallbackInfo ci) {
        var entity = Entity.class.cast(this);
        if (EntityMotionGuard.shouldBlockTeleport(
                entity, entity.position().add(x, y, z))) ci.cancel();
    }

    @Inject(
            method = "isAlliedTo(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$recognizeTeammates(
            Entity other,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(Entity.class.cast(this) instanceof LivingEntity source) || !(other instanceof LivingEntity target)) return;
        if (TeamRelations.areTeammates(source, target)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionRemoval(Entity.RemovalReason reason, CallbackInfo ci) {
        if (EntityExecutionService.isTerminal(Entity.class.cast(this))) return;
        var protectedByReflection = Entity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.usesFullInstanceProtection(player);
        var protectedByEntityControl = Entity.class.cast(this) instanceof LivingEntity living
                && EntityControlApi.shouldPreventRemoval(living);
        var protectedBySurvivalDefense = Entity.class.cast(this) instanceof LivingEntity living
                && SurvivalDefense.protects(living, SurvivalDefenseAspect.REMOVAL);
        if ((protectedByReflection || protectedByEntityControl || protectedBySurvivalDefense)
                && reason != Entity.RemovalReason.CHANGED_DIMENSION
                && reason != Entity.RemovalReason.UNLOADED_WITH_PLAYER
                && reason != Entity.RemovalReason.UNLOADED_TO_CHUNK) {
            ci.cancel();
        }
    }

    @Inject(method = "isAlive", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionAlive(CallbackInfoReturnable<Boolean> cir) {
        if (EntityExecutionService.isTerminal(Entity.class.cast(this))) {
            cir.setReturnValue(false);
            return;
        }
        if (Entity.class.cast(this) instanceof LivingEntity living
                && SurvivalDefense.protects(living, SurvivalDefenseAspect.DEATH_STATE)
                || Entity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.shouldForceAlive(player)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "setInvisible", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionVisibility(boolean invisible, CallbackInfo ci) {
        if (invisible && Entity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.shouldPreventInvisibility(player)) {
            ci.cancel();
        }
    }

    @Inject(method = "isInvisible", at = @At("RETURN"), cancellable = true)
    private void academy$protectVectorReflectionVisibleState(CallbackInfoReturnable<Boolean> cir) {
        if (Entity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.shouldPreventInvisibility(player)) {
            cir.setReturnValue(false);
        }
    }

    @ModifyVariable(method = "setTicksFrozen", at = @At("HEAD"), argsOnly = true)
    private int academy$protectVectorReflectionFrozenTicks(int ticks) {
        if (ticks > 0 && Entity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.usesFullInstanceProtection(player)) {
            return 0;
        }
        return ticks;
    }

    @Inject(method = "kill", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorReflectionKill(CallbackInfo ci) {
        if (EntityExecutionService.isTerminal(Entity.class.cast(this))) return;
        if (Entity.class.cast(this) instanceof LivingEntity living
                && SurvivalDefense.protects(living, SurvivalDefenseAspect.DEATH_STATE)) {
            SurvivalDefense.repairNow(living);
            ci.cancel();
        } else if (Entity.class.cast(this) instanceof ServerPlayer player
                && VectorReflection.Server.usesFullInstanceProtection(player)) {
            VectorReflection.Server.maintainProtection(player);
            ci.cancel();
        }
    }

    @Inject(method = "markHurt", at = @At("HEAD"), cancellable = true)
    private void academy$protectVectorDamageMarker(CallbackInfo ci) {
        if (Entity.class.cast(this) instanceof ServerPlayer player
                && (VectorReflection.Server.usesFullInstanceProtection(player)
                || DefenseFeedbackSuppression.isSuppressed(player))) {
            ci.cancel();
        }
    }
}
