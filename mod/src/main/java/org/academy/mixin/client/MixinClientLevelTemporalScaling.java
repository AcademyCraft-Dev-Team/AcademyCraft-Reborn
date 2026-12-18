package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.ClientClockManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.academy.internal.client.time.TemporalBlockEntityPresentation;
import org.academy.internal.client.time.TemporalClientClocks;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.client.time.TemporalWeatherPresentation;
import org.academy.internal.common.time.ClientBlockEntityTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientLevel.class, priority = 1900)
public abstract class MixinClientLevelTemporalScaling implements ClientBlockEntityTicks {
    @org.spongepowered.asm.mixin.injection.Inject(method = "removeEntity", at = @At("HEAD"))
    private void academy$retainCutSource(int id, Entity.RemovalReason reason, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        var target = ((ClientLevel) (Object) this).getEntity(id);
        if (target != null) org.academy.internal.client.render.entitycut.EntityCutClient.retainBeforeRemoval(target);
    }

    @Unique private long academy$weatherEffectTick;

    @WrapOperation(method = "tickTime", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel$ClientLevelData;setGameTime(J)V"))
    private void academy$advanceDimensionClock(ClientLevel.ClientLevelData data, long vanillaTime, Operation<Void> original) {
        int ticks = TemporalClientClocks.dimensionTicks((ClientLevel) (Object) this);
        if (ticks != 0) original.call(data, vanillaTime - 1 + ticks);
    }

    @WrapOperation(method = "tickTime", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/ClientClockManager;tick(J)V"))
    private void academy$advanceServerClock(ClientClockManager manager, long vanillaTime, Operation<Void> original) {
        original.call(manager, TemporalClientClocks.advanceServerCursor((ClientLevel) (Object) this, vanillaTime));
    }

    @Inject(method = "setTimeFromServer", at = @At("HEAD"), cancellable = true)
    private void academy$readServerClockCursor(long time, CallbackInfo ci) {
        if (TemporalClientClocks.synchronizeServerCursor((ClientLevel) (Object) this, time)) ci.cancel();
    }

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

    @WrapOperation(method = "tickNonPassenger", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private void academy$trackParticleSource(Entity entity, Operation<Void> original) {
        if (TemporalReplayClient.active()) TemporalParticleHistory.emit(entity, () -> original.call(entity));
        else original.call(entity);
    }

    @WrapOperation(method = "tickPassenger", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;rideTick()V"))
    private void academy$trackPassengerParticleSource(Entity passenger, Operation<Void> original) {
        if (TemporalReplayClient.active()) TemporalParticleHistory.emit(passenger, () -> original.call(passenger));
        else original.call(passenger);
    }

    @Inject(method = "removeEntity", at = @At("HEAD"), cancellable = true)
    private void academy$finishDeathBeforeDiscard(int id, Entity.RemovalReason reason, CallbackInfo ci) {
        if (reason == Entity.RemovalReason.DISCARDED
                && TemporalEntityPresentation.deferDeathRemoval(((ClientLevel) (Object) this).getEntity(id))) ci.cancel();
    }

    @Inject(method = "addEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;removeEntity(ILnet/minecraft/world/entity/Entity$RemovalReason;)V"))
    private void academy$clearDeathForReplacement(Entity replacement, CallbackInfo ci) {
        TemporalEntityPresentation.replaceEntity(((ClientLevel) (Object) this).getEntity(replacement.getId()));
    }

    @WrapMethod(method = "tickWeatherEffects")
    private void academy$dispatchWeatherEffects(Operation<Void> original) {
        TemporalWeatherPresentation.dispatchEffects((ClientLevel) (Object) this, time -> {
            academy$weatherEffectTick = time;
            original.call();
        });
    }

    @WrapOperation(method = "tickWeatherEffects", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getGameTime()J"))
    private long academy$sampleWeatherEffectTick(ClientLevel level, Operation<Long> original) {
        return academy$weatherEffectTick;
    }
}
