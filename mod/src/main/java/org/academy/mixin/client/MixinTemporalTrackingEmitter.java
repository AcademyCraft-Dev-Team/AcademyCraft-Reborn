package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.particle.TrackingEmitter;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(TrackingEmitter.class)
public abstract class MixinTemporalTrackingEmitter {

    @WrapMethod(method = "tick")
    private void academy$trackEmitter(Operation<Void> original) {
        if (TemporalReplayClient.active()) {
            var entity = ((TrackingEmitter) (Object) this).entity;
            var track = TemporalReplayClient.track(entity);
            if (track != null && track.playing()) return;
            TemporalParticleHistory.emit(entity, () -> original.call());
        } else {
            original.call();
        }
    }
}
