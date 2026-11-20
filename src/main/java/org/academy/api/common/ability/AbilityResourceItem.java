package org.academy.api.common.ability;

import net.minecraft.world.item.ItemStack;

/** A portable, stack-owned MP reservoir. Amounts are expressed in the category's MP units. */
public interface AbilityResourceItem {
    enum Type { COMPRESSED_AIR, IRON_SAND }

    Type resourceType();
    float getResourceStored(ItemStack stack);
    float getResourceCapacity(ItemStack stack);
    float receiveResource(ItemStack stack, float amount, boolean simulate);
    float extractResource(ItemStack stack, float amount, boolean simulate);
}
