package org.academy.mixin.common;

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
        if ((Object) this instanceof LivingEntity entity) {
            ExternalAttachmentFields.observe(entity, type, cir.getReturnValue());
        }
    }

    @Inject(method = "setData", at = @At("RETURN"))
    private <T> void academy$observeInstalledExternalAttachment(AttachmentType<T> type, T value,
                                                                CallbackInfoReturnable<T> cir) {
        if ((Object) this instanceof LivingEntity entity) {
            ExternalAttachmentFields.observe(entity, type, value);
        }
    }
}
