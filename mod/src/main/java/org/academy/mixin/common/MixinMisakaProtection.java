package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.protection.MisakaProtectionRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({Entity.class, LivingEntity.class})
public abstract class MixinMisakaProtection {
    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void academy$misakaRemove(Entity.RemovalReason reason, CallbackInfo ci) {
        if (MisakaProtectionRuntime.fallback() && !MisakaLifecycleGuard.allowRemoval(Entity.class.cast(this), reason))
            ci.cancel();
    }

    @Inject(method = "kill", at = @At("HEAD"), cancellable = true)
    private void academy$misakaKill(CallbackInfo ci) {
        if (MisakaProtectionRuntime.fallback() && MisakaProtectionRuntime.blocksDeath(Entity.class.cast(this)))
            ci.cancel();
    }

    @ModifyReturnValue(method = "isAlive", at = @At("RETURN"))
    private boolean academy$misakaAlive(boolean vanilla) {
        return MisakaProtectionRuntime.fallback() ? MisakaLifecycleGuard.isAlive(Entity.class.cast(this), vanilla) : vanilla;
    }
}
