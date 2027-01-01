package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import org.academy.internal.common.ability.accelerator.reflection.ExternalAttachmentFields;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(value = AttachmentHolder.class, remap = false)
abstract class MixinExternalAttachmentHolder {
    @Inject(method = {"getData", "getExistingDataOrNull"}, at = @At("RETURN"))
    private <T> void academy$observeExternalAttachment(AttachmentType<T> type, CallbackInfoReturnable<T> cir) {
        if (AttachmentHolder.class.cast(this) instanceof LivingEntity entity) {
            ExternalAttachmentFields.observe(entity, type, cir.getReturnValue());
        }
    }

    @Inject(method = "setData", at = @At("RETURN"))
    private <T> void academy$observeInstalledExternalAttachment(AttachmentType<T> type, T value,
                                                                CallbackInfoReturnable<T> ignoredCir) {
        if (AttachmentHolder.class.cast(this) instanceof LivingEntity entity) {
            ExternalAttachmentFields.observe(entity, type, value);
        }
    }

    @WrapMethod(method = "serializeAttachments(Lnet/minecraft/world/level/storage/ValueOutput;Ljava/util/function/Predicate;)V")
    private void academy$bypassExternalFieldGuardDuringSerialize(ValueOutput output, Predicate<AttachmentType<?>> filter,
                                                                 Operation<Void> original) {
        ExternalAttachmentFields.enterBypass(this);
        try {
            original.call(output, filter);
        } finally {
            ExternalAttachmentFields.exitBypass(this);
        }
    }

    @WrapMethod(method = "deserializeAttachments(Lnet/minecraft/world/level/storage/ValueInput;Ljava/util/function/Predicate;)V")
    private void academy$bypassExternalFieldGuardDuringDeserialize(ValueInput input, Predicate<AttachmentType<?>> filter,
                                                                   Operation<Void> original) {
        ExternalAttachmentFields.enterBypass(this);
        try {
            original.call(input, filter);
        } finally {
            ExternalAttachmentFields.exitBypass(this);
        }
    }
}
