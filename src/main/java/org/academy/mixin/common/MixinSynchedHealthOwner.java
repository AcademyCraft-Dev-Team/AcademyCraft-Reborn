package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.network.syncher.SyncedDataHolder;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.entitycontrol.HealthDataOwner;
import org.academy.internal.common.entitycontrol.ShieldDataOwner;
import org.academy.api.server.entity.AnalyzedShieldPools;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SynchedEntityData.class)
public abstract class MixinSynchedHealthOwner {
    @Shadow @Final private SyncedDataHolder entity;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void academy$bindHealthItem(SyncedDataHolder holder, SynchedEntityData.DataItem<?>[] items, CallbackInfo ignoredCi) {
        if (holder instanceof LivingEntity living) {
            var id = LivingHealthDataAccessor.academy$healthAccessor().id();
            if (id < items.length) ((HealthDataOwner) items[id]).academy$bindHealthOwner(living);
        } else if (holder instanceof Entity subject) {
            AnalyzedShieldPools.accessor(subject).ifPresent(accessor -> {
                if (accessor.id() < items.length) ((ShieldDataOwner) items[accessor.id()]).academy$bindShieldOwner(subject);
            });
        }
    }

    @ModifyReturnValue(method = "get", at = @At("RETURN"))
    private Object academy$projectAnalyzedShield(Object observed, EntityDataAccessor<?> accessor) {
        if (entity instanceof Entity subject && !(subject instanceof LivingEntity)) {
            return AnalyzedShieldPools.projectRead(subject, accessor, observed);
        }
        return observed;
    }

    @ModifyVariable(method = "set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Object academy$boundHealthSet(Object requested, EntityDataAccessor<?> accessor, Object ignoredValue) {
        return academy$boundHealth(accessor, requested);
    }

    @ModifyVariable(method = "set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;Z)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Object academy$boundForcedHealthSet(Object requested, EntityDataAccessor<?> accessor,
                                               Object ignoredValue, boolean ignoredForceDirty) {
        return academy$boundHealth(accessor, requested);
    }

    @Unique
    private Object academy$boundHealth(EntityDataAccessor<?> accessor, Object requested) {
        if (entity instanceof LivingEntity living && requested instanceof Float health
                && accessor.id() == LivingHealthDataAccessor.academy$healthAccessor().id()) {
            return VitalSuppressionService.clampHealthWrite(living, health);
        }
        return requested;
    }
}
