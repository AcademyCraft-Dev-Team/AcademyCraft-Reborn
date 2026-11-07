package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.ability.EntityExecutionClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class MixinClientEntityExecution {
    @Inject(method = "addEntity", at = @At("HEAD"), cancellable = true)
    private void academy$rejectExecutedClientIdentity(Entity entity, CallbackInfo ci) {
        if (EntityExecutionClient.rejectAdmission(entity)) ci.cancel();
    }
}
