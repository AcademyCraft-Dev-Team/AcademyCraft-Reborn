package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.portal.TeleportTransition;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.protection.MisakaProtectionRuntime;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class MixinMisakaLifecycleEntity {
    @Inject(method = "canAddPassenger", at = @At("HEAD"), cancellable = true)
    private void academy$misakaPassenger(Entity passenger, CallbackInfoReturnable<Boolean> cir) {
        if (passenger instanceof MisakaSisterEntity && Entity.class.cast(this) instanceof Player player) {
            cir.setReturnValue(player.getPassengers().isEmpty());
        }
    }

    @WrapOperation(method = "startRiding(Lnet/minecraft/world/entity/Entity;ZZ)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityType;canSerialize()Z"))
    private boolean academy$misakaMount(EntityType<?> type, Operation<Boolean> original) {
        return (Object) this instanceof MisakaSisterEntity && type == EntityTypes.PLAYER || original.call(type);
    }

    @Inject(method = "setRemoved", at = @At("HEAD"), cancellable = true)
    private void academy$misakaSetRemoved(Entity.RemovalReason reason, CallbackInfo ci) {
        if (MisakaProtectionRuntime.fallback() && !MisakaLifecycleGuard.allowRemoval(Entity.class.cast(this), reason))
            ci.cancel();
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

    @WrapOperation(method = "teleport", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;teleportCrossDimension(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/world/entity/Entity;"))
    private @Nullable Entity academy$completeMisakaTransfer(Entity instance, ServerLevel oldLevel, ServerLevel newLevel,
                                                            TeleportTransition transition, Operation<Entity> original) {
        MisakaLifecycleGuard.beginTransfer(instance, newLevel);
        Entity result = null;
        boolean completed = false;
        try {
            result = original.call(instance, oldLevel, newLevel, transition);
            completed = true;
        } finally {
            Entity repaired = MisakaLifecycleGuard.finishTransfer(instance, result);
            if (completed) result = repaired;
        }
        return result;
    }

    @Inject(method = "setLevelCallback", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaCallback(EntityInLevelCallback callback, CallbackInfo ci) {
        if (!MisakaLifecycleGuard.allowLevelCallback(Entity.class.cast(this), callback)) ci.cancel();
    }

    @Inject(method = "onRemoval", at = @At("RETURN"))
    private void academy$finishMisakaRemoval(Entity.RemovalReason reason, CallbackInfo ignoredCi) {
        MisakaLifecycleGuard.onRemoval(Entity.class.cast(this), reason);
    }

}
