package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.entitycontrol.HealthDataOwner;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.academy.internal.server.entity.EntityDeathRuntime;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Protects the actual data value, including writes that bypass LivingEntity.setHealth. */
@Mixin(SynchedEntityData.DataItem.class)
public abstract class MixinHealthDataItem implements HealthDataOwner {
    @Unique private @Nullable LivingEntity academy$healthOwner;

    @Override public void academy$bindHealthOwner(LivingEntity owner) { academy$healthOwner = owner; }

    @ModifyVariable(method = "setValue", at = @At("HEAD"), argsOnly = true)
    private Object academy$boundHealthValue(Object requested) {
        return academy$healthOwner != null && requested instanceof Float health
                ? VitalSuppressionService.clampHealthWrite(academy$healthOwner, health) : requested;
    }

    @WrapOperation(method = "setValue", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/network/syncher/SynchedEntityData$DataItem;value:Ljava/lang/Object;"))
    private void academy$submitHealth(SynchedEntityData.DataItem<?> item, Object requested, Operation<Void> original) {
        if (academy$healthOwner != null && (EntityExecutionService.isTerminal(academy$healthOwner)
                || EntityDeathRuntime.isLethal(academy$healthOwner))) {
            original.call(item, Float.valueOf(0));
            return;
        }
        if (academy$healthOwner != null && MisakaVitalState.protects(academy$healthOwner)) {
            MisakaVitalState.writeHealthData(academy$healthOwner, requested, value -> VitalSuppressionService.commitHealthWrite(
                    academy$healthOwner, (float) value, bounded -> {
                float settled = (float) bounded;
                original.call(item, Float.valueOf(settled));
                return item.getValue() instanceof Float actual && Float.compare(actual, settled) == 0;
            }));
            return;
        }
        if (academy$healthOwner == null || !(requested instanceof Float value) || !(item.getValue() instanceof Float current)) {
            original.call(item, requested);
            return;
        }
        if (academy$healthOwner instanceof ServerPlayer player
                && VectorReflection.Server.usesFullInstanceProtection(player)) {
            VectorHealthLedger.arm(player);
        }
        var guarded = VectorHealthLedger.guardWrite(academy$healthOwner, value);
        HealthLossGuards.commit(academy$healthOwner, current, guarded, protectedValue -> VitalSuppressionService.commitHealthWrite(
                academy$healthOwner, (float) protectedValue, bounded -> {
            var settled = (float) bounded;
            original.call(item, Float.valueOf(settled));
            var accepted = item.getValue() instanceof Float actual && Float.compare(actual, settled) == 0;
            if (accepted) VectorHealthLedger.recordWrite(academy$healthOwner, settled);
            return accepted;
        }));
    }
}
