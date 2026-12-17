package org.academy.mixin.common;

import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.function.Function;

@Mixin(value = AttachmentType.class, remap = false)
public interface AttachmentTypeAccessor<T> {
    @Accessor("defaultValueSupplier")
    Function<IAttachmentHolder, T> academy$getDefaultValueSupplier();
}
