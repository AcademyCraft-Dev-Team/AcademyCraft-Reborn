package org.academy.api.common.ability;

import net.minecraft.world.item.ItemStack;

public interface AbilityResourceItem {
    Type resourceType();

    float getResourceStored(ItemStack stack);

    float getResourceCapacity(ItemStack stack);

    float receiveResource(ItemStack stack, float amount, boolean simulate);

    float extractResource(ItemStack stack, float amount, boolean simulate);

    enum Type {COMPRESSED_AIR, IRON_SAND}
}
