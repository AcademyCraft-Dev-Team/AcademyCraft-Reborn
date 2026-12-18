package org.academy.internal.server.ability;

import org.academy.api.server.ability.PortableAbilityResources;
import org.academy.api.server.ability.PortableAbilityResources.*;
import org.academy.api.server.ability.*;

import org.academy.internal.server.ability.AbilitySystemServer;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.academy.api.common.ability.AbilityResourceItem;
import org.academy.internal.common.ability.AbilityCategories;
import org.jspecify.annotations.Nullable;

public final class PortableAbilityResourcesBinding implements PortableAbilityResources.Provider {
    @Override
    public AbilityResourceItem.@Nullable Type resourceType(org.academy.api.common.ability.AbilityCategory category) {
        if (category == AbilityCategories.AEROMANIP.get()) return AbilityResourceItem.Type.COMPRESSED_AIR;
        if (category == AbilityCategories.ELECTROMASTER.get()) return AbilityResourceItem.Type.IRON_SAND;
        return null;
    }

    @Override
    public boolean canFill(ServerPlayer player, ItemStack stack) {
        return player.isAlive() && !player.isSpectator()

                && stack.getItem() instanceof AbilityResourceItem item
                && item.resourceType() == PortableAbilityResources.resourceType(AbilitySystemServer.getSystem(player)
                .getPlayerAbilityCategory(player.getUUID()));
    }

    @Override
    public float fill(ServerPlayer player, ItemStack stack, float limit) {
        if (!player.level().getServer().isSameThread()) throw new IllegalStateException("Resource filling requires the server thread");
        if (!Float.isFinite(limit) || limit <= 0 || !canFill(player, stack)) return 0;
        var item = (AbilityResourceItem) stack.getItem();
        var system = AbilitySystemServer.getSystem(player);
        float amount = Math.min(limit, item.getResourceCapacity(stack) - item.getResourceStored(stack));
        amount = Math.min(amount, Math.max(0, system.getPlayerAvailableCP(player.getUUID())));
        if (amount <= 0) return 0;
        var payment = system.itemCpAccount(player, stack.getItem(), 1).debit(amount);
        if (payment == null) return 0;
        float inserted = item.receiveResource(stack, amount, false);
        if (Math.abs(inserted - amount) > 1.0e-4) {
            item.extractResource(stack, inserted, false);
            payment.rollback();
            return 0;
        }
        payment.commit();
        player.getInventory().setChanged();
        system.schedulePlayerSync(player.getUUID(), org.academy.api.common.ability.SyncTypes.CP_DATA);
        return inserted;
    }
}
