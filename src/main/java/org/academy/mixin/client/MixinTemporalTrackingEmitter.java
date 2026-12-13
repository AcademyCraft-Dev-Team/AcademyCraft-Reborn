package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.particle.TrackingEmitter;
import net.minecraft.world.entity.Entity;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(TrackingEmitter.class)
public abstract class MixinTemporalTrackingEmitter {
    @Shadow @Final private Entity entity;

    @WrapMethod(method = "tick")
    private void academy$trackEmitter(Operation<Void> original) {
        if (TemporalReplayClient.active()) {
            var track = TemporalReplayClient.track(entity);
            if (track != null && track.playing()) return;
            TemporalParticleHistory.emit(entity, () -> original.call());
        } else {
            original.call();
        }
    }
}
