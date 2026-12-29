package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import org.academy.api.common.network.PlayerInput;
import org.academy.api.server.damage.DamageRuleExtensions;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.accelerator.reflection.VectorAttackScope;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.entitycontrol.ImagineBreakerHealthAccess;
import org.academy.internal.common.structure.space.NativeStructureDimensions;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.server.damage.DefenseFeedbackSuppression;
import org.academy.internal.server.effect.EntityCutEffectRuntime;
import org.academy.internal.server.time.TemporalRuntime;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(ServerPlayer.class)
public abstract class MixinServerPlayer extends Player implements ImagineBreakerHealthAccess, PlayerInput.Source {
    @Unique
    private @Nullable PlayerInput academy$lastInput;

    private MixinServerPlayer(Level level, BlockPos position, float yaw, GameProfile gameProfile) {
        super(level, position, yaw, gameProfile);
    }

    @Override
    public @Nullable PlayerInput academy$lastPlayerInput() {
        if (academy$lastInput == null) return null;
        return academy$inputPaused() ? PlayerInput.EMPTY : academy$lastInput;
    }

    @Override
    public void academy$updatePlayerInput(PlayerInput input) {
        academy$lastInput = academy$inputPaused() ? PlayerInput.EMPTY : input;
    }

    @Unique
    private boolean academy$inputPaused() {
        if (!isAlive() || isRemoved()) return true;
        var context = (MinecraftServerContext) level().getServer();
        return context != null && context.hasAcademyCraftServer()
                && ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService())
                .isPlayerSimulationPaused(ServerPlayer.class.cast(this));
    }

    @Inject(method = "die", at = @At("TAIL"))
    private void academy$confirmPlayerCutDeath(DamageSource ignoredSource, CallbackInfo ignoredCi) {
        EntityCutEffectRuntime.playerDeathAccepted(ServerPlayer.class.cast(this));
    }

    @Override
    public void imaginebreaker(float amount) {
        VectorReflection.Server.imaginebreaker(ServerPlayer.class.cast(this), amount);
    }

    @Inject(
            method = "changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardPlayerTeleportTransition(
            DimensionTransition ignoredTransition,
            CallbackInfoReturnable<@Nullable Entity> cir
    ) {
        if (EntityMotionGuard.shouldBlockTeleport(ServerPlayer.class.cast(this))) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardSimplePlayerTeleport(double ignoredX, double ignoredY, double ignoredZ, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockTeleport(ServerPlayer.class.cast(this))) ci.cancel();
    }

    @Inject(method = "teleportRelative", at = @At("HEAD"), cancellable = true)
    private void academy$guardRelativePlayerTeleport(double ignoredX, double ignoredY, double ignoredZ, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockTeleport(ServerPlayer.class.cast(this))) ci.cancel();
    }

    @Inject(method = "moveTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardPlayerPositionSnap(double ignoredX, double ignoredY, double ignoredZ, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockPositionSnap(ServerPlayer.class.cast(this))) ci.cancel();
    }

    @Inject(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardPlayerLevelTeleport(
            ServerLevel level,
            double ignoredX,
            double ignoredY,
            double ignoredZ,
            Set<RelativeMovement> ignoredRelatives,
            float ignoredYRot,
            float ignoredXRot,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (NativeStructureDimensions.blocksTravel(level(), level)
                || EntityMotionGuard.shouldBlockTeleport(ServerPlayer.class.cast(this))) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardPlayerLevelTeleport(ServerLevel level, double ignoredX, double ignoredY, double ignoredZ,
                                                   float ignoredYaw, float ignoredPitch, CallbackInfo ci) {
        if (NativeStructureDimensions.blocksTravel(level(), level)
                || EntityMotionGuard.shouldBlockTeleport(ServerPlayer.class.cast(this))) ci.cancel();
    }

    @Inject(method = "indicateDamage(DD)V", at = @At("HEAD"), cancellable = true)
    private void academy$suppressDefenseHurtShake(double ignoredXd, double ignoredZd, CallbackInfo ci) {
        if (DefenseFeedbackSuppression.isSuppressed(ServerPlayer.class.cast(this))) ci.cancel();
    }

    @WrapMethod(method = "hurt")
    private boolean academy$vectorAttack(DamageSource source, float damage, Operation<Boolean> original) {
        return VectorAttackScope.attack(ServerPlayer.class.cast(this), source, () -> original.call(source, damage));
    }

    @WrapMethod(method = "isInvulnerableTo")
    private boolean academy$vectorQuery(DamageSource source, Operation<Boolean> original) {
        return VectorAttackScope.query(ServerPlayer.class.cast(this), source, () -> original.call(source));
    }

    @SuppressWarnings("UnnecessarySuperQualifier")
    @Redirect(
            method = "hurt",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Player;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"
            )
    )
    private boolean academy$redirectDamage(Player instance, DamageSource source, float damage) {
        if (TrueDamageCompatibility.isHurtProbe(instance, source)) return super.hurt(source, damage);
        var pair = VectorReflection.Server.hurtServer(instance, ((ServerPlayer) instance).serverLevel(), source, damage);
        if (!pair.getLeft()) {
            if (VectorReflection.Server.usesFullInstanceProtection(ServerPlayer.class.cast(this))) return false;
            return super.hurt(source, pair.getRight());
        }
        float remainingDamage = pair.getRight();
        if (!(remainingDamage > 0.0f) || !Float.isFinite(remainingDamage)) return false;
        return VectorReflection.Server.usesFullInstanceProtection(ServerPlayer.class.cast(this))
                ? false : super.hurt(source, remainingDamage);
    }

    @Redirect(
            method = "hurt",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;canHarmPlayer(Lnet/minecraft/world/entity/player/Player;)Z"
            )
    )
    private boolean academy$allowAddonPvp(ServerPlayer victim, Player attacker) {
        return DamageRuleExtensions.shouldBypassPvp(victim, attacker)
                || victim.canHarmPlayer(attacker);
    }
}
