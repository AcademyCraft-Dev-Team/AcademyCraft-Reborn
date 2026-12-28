package org.academy.mixin.client;

import net.minecraft.world.entity.Entity;
import org.academy.internal.client.animation.EntityRenderContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class MixinEntityOutline {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void academy$outlineColor(CallbackInfoReturnable<Integer> cir) {
        var color = EntityRenderContext.outlineColor(Entity.class.cast(this));
        if (color != null) cir.setReturnValue(color & 0xFFFFFF);
    }
}
