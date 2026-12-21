package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import org.academy.api.server.damage.DamageRuleExtensions;
import org.academy.internal.common.ability.accelerator.reflection.VectorAttackScope;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.entitycontrol.ImagineBreakerHealthAccess;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.server.damage.DefenseFeedbackSuppression;
import org.academy.internal.server.effect.EntityCutEffectRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(ServerPlayer.class)
public abstract class MixinServerPlayer extends Player implements ImagineBreakerHealthAccess {
    private MixinServerPlayer(Level level, GameProfile gameProfile) {
        super(level, gameProfile);
    }

    @Inject(method = "die", at = @At("TAIL"))
    private void academy$confirmPlayerCutDeath(DamageSource source, CallbackInfo ci) {
        EntityCutEffectRuntime.playerDeathAccepted((ServerPlayer) (Object) this);
    }

    @Override
    public void imaginebreaker(float amount) {
        VectorReflection.Server.imaginebreaker((ServerPlayer) (Object) this, amount);
    }

    @Inject(
            method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardPlayerTeleportTransition(
            TeleportTransition transition,
            CallbackInfoReturnable<ServerPlayer> cir
    ) {
        if (EntityMotionGuard.shouldBlockTeleport((ServerPlayer) (Object) this)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardSimplePlayerTeleport(double x, double y, double z, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockTeleport((ServerPlayer) (Object) this)) ci.cancel();
    }

    @Inject(method = "teleportRelative", at = @At("HEAD"), cancellable = true)
    private void academy$guardRelativePlayerTeleport(double x, double y, double z, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockTeleport((ServerPlayer) (Object) this)) ci.cancel();
    }

    @Inject(method = "snapTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardPlayerPositionSnap(double x, double y, double z, CallbackInfo ci) {
        if (EntityMotionGuard.shouldBlockPositionSnap((ServerPlayer) (Object) this)) ci.cancel();
    }

    @Inject(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FFZ)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void academy$guardPlayerLevelTeleport(
            ServerLevel level,
            double x,
            double y,
            double z,
            Set<Relative> relatives,
            float yRot,
            float xRot,
            boolean resetCamera,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (EntityMotionGuard.shouldBlockTeleport((ServerPlayer) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "indicateDamage(DD)V", at = @At("HEAD"), cancellable = true)
    private void academy$suppressDefenseHurtShake(double xd, double zd, CallbackInfo ci) {
        if (DefenseFeedbackSuppression.isSuppressed((ServerPlayer) (Object) this)) ci.cancel();
    }

    @WrapMethod(method = "hurtServer")
    private boolean academy$vectorAttack(ServerLevel level, DamageSource source, float damage, Operation<Boolean> original) {
        return VectorAttackScope.attack((ServerPlayer) (Object) this, source, () -> original.call(level, source, damage));
    }

    @WrapMethod(method = "isInvulnerableTo")
    private boolean academy$vectorQuery(ServerLevel level, DamageSource source, Operation<Boolean> original) {
        return VectorAttackScope.query((ServerPlayer) (Object) this, source, () -> original.call(level, source));
    }

    @SuppressWarnings("UnnecessarySuperQualifier")
    @Redirect(
            method = "hurtServer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Player;hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z"
            )
    )
    public boolean redirectHurtServer(Player instance, ServerLevel level, DamageSource source, float damage) {
        if (TrueDamageCompatibility.isHurtProbe(instance, source)) return super.hurtServer(level, source, damage);
        var pair = VectorReflection.Server.hurtServer(instance, level, source, damage);
        if (!pair.getLeft()) {
            if (VectorReflection.Server.usesFullInstanceProtection((ServerPlayer) (Object) this)) return false;
            return super.hurtServer(level, source, pair.getRight());
        }
        var remainingDamage = pair.getRight();
        if (!(remainingDamage > 0.0f) || !Float.isFinite(remainingDamage)) return false;
        return VectorReflection.Server.usesFullInstanceProtection((ServerPlayer) (Object) this)
                ? false : super.hurtServer(level, source, remainingDamage);
    }

    @Redirect(
            method = "hurtServer",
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
