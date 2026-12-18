package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.server.level.Ticket;
import net.minecraft.world.level.TicketStorage;
import org.academy.internal.server.world.level.storage.TicketListRecovery;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Iterator;
import java.util.List;

@Mixin(TicketStorage.class)
public abstract class MixinTicketStorage {
    @ModifyReceiver(method = "removeTicketIf", at = @At(value = "INVOKE",
            target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private List<Ticket> academy$checkTicketCount(List<Ticket> tickets,
                                                  @Local Long2ObjectMap.Entry<List<Ticket>> entry) {
        if (tickets.getClass() == ObjectArrayList.class && tickets instanceof ObjectArrayList<?> list
                && list.size() > list.elements().length) {
            return TicketListRecovery.beforeIteration(entry, list);
        }
        return tickets;
    }

    @WrapOperation(method = "removeTicketIf", at = @At(value = "INVOKE", target = "Ljava/util/Iterator;remove()V"))
    private void academy$removeExpiredTicket(Iterator<Ticket> iterator, Operation<Void> original,
                                             @Local Long2ObjectMap.Entry<List<Ticket>> entry,
                                             @Local Ticket ticket, @Local LocalRef<Iterator<Ticket>> cursor) {
        try {
            original.call(iterator);
        } catch (ArrayIndexOutOfBoundsException failure) {
            cursor.set(TicketListRecovery.afterFailedRemoval(entry, iterator, ticket, failure));
        }
    }
}
