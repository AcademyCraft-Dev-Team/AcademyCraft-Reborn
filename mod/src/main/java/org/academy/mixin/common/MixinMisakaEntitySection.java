package org.academy.mixin.common;

import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntitySection.class)
public abstract class MixinMisakaEntitySection<T extends EntityAccess> {
    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void academy$guardMisakaSectionRemoval(T entity, CallbackInfoReturnable<Boolean> cir) {
        if (!MisakaLifecycleGuard.allowIndexMutation(entity, MisakaLifecycleGuard.IndexOperation.SECTION))
            cir.setReturnValue(false);
    }
}
