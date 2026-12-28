package org.academy.mixin.common;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.protection.MisakaProtectionRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({Entity.class, Mob.class})
public abstract class MixinMisakaDimensionExit {
    @Inject(method = "removeAfterChangingDimensions", at = @At("HEAD"), cancellable = true)
    private void academy$misakaDimensionExit(CallbackInfo ci) {
        if (MisakaProtectionRuntime.fallback() && !MisakaLifecycleGuard.allowRemoval(
                Entity.class.cast(this), Entity.RemovalReason.CHANGED_DIMENSION)) ci.cancel();
    }
}
