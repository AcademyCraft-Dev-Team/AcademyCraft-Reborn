package org.academy.mixin.common;

import net.minecraft.world.entity.Entity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
public abstract class MixinMisakaServerLevelCallbacks {
    @Inject(method = "onTrackingEnd(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaTrackingEnd(Entity entity, CallbackInfo ci) {
        if (!MisakaLifecycleGuard.allowIndexMutation(entity, MisakaLifecycleGuard.IndexOperation.TRACKING)) ci.cancel();
    }

    @Inject(method = "onTickingEnd(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaTickingEnd(Entity entity, CallbackInfo ci) {
        if (!MisakaLifecycleGuard.allowIndexMutation(entity, MisakaLifecycleGuard.IndexOperation.TICK)) ci.cancel();
    }
}
