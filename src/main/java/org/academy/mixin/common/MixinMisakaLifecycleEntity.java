package org.academy.mixin.common;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.portal.TeleportTransition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class MixinMisakaLifecycleEntity {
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
        if (!MisakaLifecycleGuard.allowLevelCallback((Entity) (Object) this, callback)) ci.cancel();
    }

    @Inject(method = "onRemoval", at = @At("RETURN"))
    private void academy$finishMisakaRemoval(Entity.RemovalReason reason, CallbackInfo ci) {
        MisakaLifecycleGuard.onRemoval((Entity) (Object) this, reason);
    }

}
