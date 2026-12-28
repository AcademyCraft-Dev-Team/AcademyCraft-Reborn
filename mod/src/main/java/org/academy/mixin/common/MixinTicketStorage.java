package org.academy.mixin.common;

import net.minecraft.server.level.Ticket;
import net.minecraft.util.SortedArraySet;
import org.academy.AcademyCraft;
import org.academy.internal.server.world.level.storage.TicketListRecovery;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Iterator;

@Mixin(SortedArraySet.class)
public abstract class MixinTicketStorage<T> {
    @Shadow
    private T[] contents;

    @Shadow
    private int size;

    @Inject(method = "iterator", at = @At("HEAD"))
    private void academy$checkTicketCount(CallbackInfoReturnable<Iterator<T>> ignoredCir) {
        academy$repairTicketCount();
    }

    @Inject(method = "removeInternal", at = @At("HEAD"))
    private void academy$checkTicketRemoval(int ignoredIndex, CallbackInfo ignoredCi) {
        academy$repairTicketCount();
    }

    @Unique
    private void academy$repairTicketCount() {
        if (contents.length == 0 || !(contents[0] instanceof Ticket<?>)) return;
        var recovered = TicketListRecovery.recoverSize(contents, size);
        if (size == recovered) return;
        AcademyCraft.LOGGER.warn("Recovered chunk tickets with invalid size={}, capacity={}, remaining={}",
                size, contents.length, recovered);
        size = recovered;
    }
}
