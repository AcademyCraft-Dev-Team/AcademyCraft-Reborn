package org.academy.addon.common.world.item;

import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.ItemStack;
import org.academy.addon.common.darkmatter.DarkmatterShape;

public final class DarkmatterArrowItem extends ArrowItem implements DarkmatterShapedItem {
    public DarkmatterArrowItem(Properties properties) {
        super(DarkmatterNativeItemSupport.ammunitionProperties(properties));
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return true;
    }

    @Override
    public int getEnchantmentValue() {
        return DarkmatterNativeItemSupport.ENCHANTABILITY;
    }

    @Override
    public DarkmatterShape darkmatterShape() {
        return DarkmatterShape.ARROW;
    }

    @Override
    public boolean usesDarkmatterIntegrity() {
        return false;
    }
}
