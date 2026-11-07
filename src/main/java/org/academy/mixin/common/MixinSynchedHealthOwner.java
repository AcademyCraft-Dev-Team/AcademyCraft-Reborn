package org.academy.mixin.common;

import net.minecraft.network.syncher.SyncedDataHolder;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.entitycontrol.HealthDataOwner;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SynchedEntityData.class)
public abstract class MixinSynchedHealthOwner {
    @Shadow @Final private SyncedDataHolder entity;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$bindHealthItem(SyncedDataHolder holder, SynchedEntityData.DataItem<?>[] items, CallbackInfo ci) {
        if (!(holder instanceof LivingEntity living)) return;
        var id = LivingHealthDataAccessor.academy$healthAccessor().id();
        if (id < items.length) ((HealthDataOwner) items[id]).academy$bindHealthOwner(living);
    }

    @ModifyVariable(method = "set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Object academy$boundHealthSet(Object requested, EntityDataAccessor<?> accessor, Object value) {
        return academy$boundHealth(accessor, requested);
    }

    @ModifyVariable(method = "set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;Z)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Object academy$boundForcedHealthSet(Object requested, EntityDataAccessor<?> accessor,
                                               Object value, boolean forceDirty) {
        return academy$boundHealth(accessor, requested);
    }

    @org.spongepowered.asm.mixin.Unique
    private Object academy$boundHealth(EntityDataAccessor<?> accessor, Object requested) {
        if (entity instanceof LivingEntity living && requested instanceof Float health
                && accessor.id() == LivingHealthDataAccessor.academy$healthAccessor().id()) {
            return VitalSuppressionService.clampHealthWrite(living, health);
        }
        return requested;
    }
}
