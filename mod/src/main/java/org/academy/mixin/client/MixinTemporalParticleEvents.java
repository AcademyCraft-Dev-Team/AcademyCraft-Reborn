package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientPacketListener.class)
public abstract class MixinTemporalParticleEvents {
    @WrapOperation(method = "handleEntityEvent", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;handleEntityEvent(B)V"))
    private void academy$trackEventParticles(Entity entity, byte event, Operation<Void> original) {
        if (TemporalReplayClient.active()) TemporalParticleHistory.emit(entity, () -> original.call(entity, event));
        else original.call(entity, event);
    }
}
