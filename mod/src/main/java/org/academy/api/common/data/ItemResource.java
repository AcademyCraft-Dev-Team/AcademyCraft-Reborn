package org.academy.api.common.data;

import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

public final class ItemResource {
    public static final Codec<ItemResource> CODEC = ItemStack.SINGLE_ITEM_CODEC.xmap(ItemResource::of, ItemResource::toStack);
    private final ItemStack stack;

    private ItemResource(ItemStack stack) {
        this.stack = stack.copyWithCount(1);
    }

    public static ItemResource of(ItemStack stack) {
        if (stack.isEmpty()) throw new IllegalArgumentException("Expected a nonempty item stack");
        return new ItemResource(stack);
    }

    public ItemStack toStack() {
        return stack.copy();
    }

    public <T> @Nullable T get(DataComponentType<T> type) {
        return stack.get(type);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ItemResource item && ItemStack.isSameItemSameComponents(stack, item.stack);
    }

    @Override
    public int hashCode() {
        return ItemStack.hashItemAndComponents(stack);
    }
}
