package org.academy.mixin.common;

import org.jspecify.annotations.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import org.academy.internal.common.ability.accelerator.reflection.ExternalAttachmentFields;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;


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

    @WrapMethod(method = "serializeAttachments")
    private @Nullable CompoundTag academy$bypassExternalFieldGuardDuringSerialize(HolderLookup.Provider registries,
                                                                                Operation<CompoundTag> original) {
        ExternalAttachmentFields.enterBypass(this);
        try {
            return original.call(registries);
        } finally {
            ExternalAttachmentFields.exitBypass(this);
        }
    }

    @WrapMethod(method = "deserializeAttachments")
    private void academy$bypassExternalFieldGuardDuringDeserialize(HolderLookup.Provider registries, CompoundTag tag,
                                                                  Operation<Void> original) {
        ExternalAttachmentFields.enterBypass(this);
        try {
            original.call(registries, tag);
        } finally {
            ExternalAttachmentFields.exitBypass(this);
        }
    }
}
