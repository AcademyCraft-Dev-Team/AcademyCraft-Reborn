package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.misaka.MisakaClientLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class MixinMisakaClientLevel {
    @Inject(method = "removeEntity", at = @At("HEAD"), cancellable = true)
    private void academy$protectClientRemoval(int id, Entity.RemovalReason reason, CallbackInfo ci) {
        Entity entity = ClientLevel.class.cast(this).getEntity(id);
        if (entity instanceof MisakaSisterEntity && !MisakaLifecycleGuard.allowRemoval(entity, reason)) ci.cancel();
    }

    @Inject(method = "addEntity", at = @At("HEAD"), cancellable = true)
    private void academy$protectClientReplacement(Entity entity, CallbackInfo ci) {
        Entity previous = ClientLevel.class.cast(this).getEntity(entity.getId());
        if ((previous instanceof MisakaSisterEntity && !MisakaLifecycleGuard.allowRemoval(previous, Entity.RemovalReason.DISCARDED))
                || (entity instanceof MisakaSisterEntity && !MisakaClientLifecycleGuard.mayAdd(entity))) ci.cancel();
    }

    @Inject(method = "addEntity", at = @At("RETURN"))
    private void academy$recordClientSister(Entity entity, CallbackInfo ignoredCi) {
        MisakaLifecycleGuard.onAdded(entity);
    }
}
