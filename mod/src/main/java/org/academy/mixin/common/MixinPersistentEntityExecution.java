package org.academy.mixin.common;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PersistentEntitySectionManager.class)
public abstract class MixinPersistentEntityExecution {
    @Inject(method = "addEntityWithoutEvent", at = @At("HEAD"), cancellable = true)
    private void academy$rejectExecutedIdentity(EntityAccess candidate, boolean ignoredExisting,
                                                CallbackInfoReturnable<Boolean> cir) {
        if (candidate instanceof Entity entity && EntityExecutionRuntime.rejectAdmission(entity)) {
            cir.setReturnValue(false);
        }
    }
}
