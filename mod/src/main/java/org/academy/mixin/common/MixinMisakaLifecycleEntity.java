package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.protection.MisakaProtectionRuntime;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(Entity.class)
public abstract class MixinMisakaLifecycleEntity {
    @Inject(method = "canAddPassenger", at = @At("HEAD"), cancellable = true)
    private void academy$misakaPassenger(Entity passenger, CallbackInfoReturnable<Boolean> cir) {
        if (passenger instanceof MisakaSisterEntity && Entity.class.cast(this) instanceof Player player) {
            cir.setReturnValue(player.getPassengers().isEmpty());
        }
    }

    @Inject(method = "setRemoved", at = @At("HEAD"), cancellable = true)
    private void academy$misakaSetRemoved(Entity.RemovalReason reason, CallbackInfo ci) {
        if (MisakaProtectionRuntime.fallback() && !MisakaLifecycleGuard.allowRemoval(Entity.class.cast(this), reason)) ci.cancel();
    }

    @ModifyReturnValue(method = "isRemoved", at = @At("RETURN"))
    private boolean academy$misakaRemoved(boolean vanilla) {
        return MisakaProtectionRuntime.fallback() ? MisakaLifecycleGuard.isRemoved(Entity.class.cast(this), vanilla) : vanilla;
    }

    @ModifyReturnValue(method = "getRemovalReason", at = @At("RETURN"))
    private Entity.@Nullable RemovalReason academy$misakaReason(Entity.@Nullable RemovalReason reason) {
        return MisakaProtectionRuntime.fallback() ? MisakaLifecycleGuard.removalReason(Entity.class.cast(this), reason) : reason;
    }

    @ModifyExpressionValue(method = {"shouldBeSaved", "saveAsPassenger"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/entity/Entity;removalReason:Lnet/minecraft/world/entity/Entity$RemovalReason;"))
    private Entity.@Nullable RemovalReason academy$misakaSaveReason(Entity.@Nullable RemovalReason reason) {
        return MisakaProtectionRuntime.fallback() ? MisakaLifecycleGuard.removalReason(Entity.class.cast(this), reason) : reason;
    }

    @WrapMethod(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z")
    private boolean academy$transferSister(ServerLevel destination, double x, double y, double z,
                                           Set<RelativeMovement> relatives, float yaw, float pitch,
                                           Operation<Boolean> original) {
        var instance = Entity.class.cast(this);
        if (!(instance instanceof MisakaSisterEntity) || instance.level() == destination) {
            return original.call(destination, x, y, z, relatives, yaw, pitch);
        }
        var rotation = Mth.clamp(pitch, -90.0F, 90.0F);
        var arrived = instance.changeDimension(new DimensionTransition(destination, new Vec3(x, y, z),
                instance.getDeltaMovement(), yaw, rotation, DimensionTransition.DO_NOTHING));
        if (arrived == null || arrived.level() != destination) return false;
        arrived.setXRot(rotation);
        arrived.setYHeadRot(yaw);
        return true;
    }

    @WrapMethod(method = "changeDimension")
    private @Nullable Entity academy$completeMisakaTransfer(DimensionTransition transition, Operation<@Nullable Entity> original) {
        var instance = Entity.class.cast(this);
        if (!(instance instanceof MisakaSisterEntity) || instance.level() == transition.newLevel()) {
            return original.call(transition);
        }
        MisakaLifecycleGuard.beginTransfer(instance, transition.newLevel());
        Entity result = null;
        try {
            result = original.call(transition);
        } finally {
            result = MisakaLifecycleGuard.finishTransfer(instance, result);
        }
        return result;
    }

    @Inject(method = "setLevelCallback", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaCallback(EntityInLevelCallback callback, CallbackInfo ci) {
        if (!MisakaLifecycleGuard.allowLevelCallback(Entity.class.cast(this), callback)) ci.cancel();
    }

    @Inject(method = "setRemoved", at = @At("RETURN"))
    private void academy$finishMisakaRemoval(Entity.RemovalReason reason, CallbackInfo ignoredCi) {
        MisakaLifecycleGuard.onRemoval(Entity.class.cast(this), reason);
    }

}
