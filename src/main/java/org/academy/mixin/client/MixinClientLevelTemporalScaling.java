package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.academy.internal.client.time.TemporalBlockEntityPresentation;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.common.time.ClientBlockEntityTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientLevel.class, priority = 1900)
public abstract class MixinClientLevelTemporalScaling implements ClientBlockEntityTicks {
    @Override
    public void academy$tickBlockEntityAtTemporalScale(TickingBlockEntity ticker) {
        TemporalBlockEntityPresentation.tick((ClientLevel) (Object) this, ticker);
    }

    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void academy$dispatchTemporalPlayerTicks(Entity entity, CallbackInfo ci) {
        if (TemporalEntityPresentation.dispatchTicks((ClientLevel) (Object) this, entity) || entity instanceof Player player
                && TemporalClientRuntime.dispatchPlayerTicks(
                        (ClientLevel) (Object) this,
                        player
                )) {
            ci.cancel();
        }
    }

    @Inject(method = "tickPassenger", at = @At("HEAD"), cancellable = true)
    private void academy$holdPassenger(Entity vehicle, Entity passenger, CallbackInfo ci) {
        if (!passenger.isRemoved() && passenger.getVehicle() == vehicle
                && TemporalEntityPresentation.hold(passenger)) ci.cancel();
    }
}
