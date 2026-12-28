package org.academy.mixin.client;

import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntityTemporalPresentation {
    @Inject(method = "handleEntityEvent", at = @At("HEAD"), cancellable = true)
    private void academy$finishDeathAnimation(byte event, CallbackInfo ci) {
        if (event == 60 && TemporalEntityPresentation.deferDeathEffect(LivingEntity.class.cast(this))) ci.cancel();
    }
}
