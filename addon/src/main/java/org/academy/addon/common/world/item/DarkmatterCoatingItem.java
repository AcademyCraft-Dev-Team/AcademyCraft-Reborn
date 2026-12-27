package org.academy.addon.common.world.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.academy.addon.common.darkmatter.DarkmatterShape;
import org.academy.addon.common.darkmatter.DarkmatterShapingProfile;
import org.academy.addon.registry.AddonItemDataComponents;

public final class DarkmatterCoatingItem extends Item implements DarkmatterShapedItem {
    public DarkmatterCoatingItem(Properties properties) {
        super(properties.stacksTo(1).component(
                AddonItemDataComponents.DARKMATTER_SHAPING_PROFILE.get(),
                DarkmatterShapingProfile.DEFAULT));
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
        return DarkmatterShape.COATING;
    }

    @Override
    public boolean usesDarkmatterIntegrity() {
        return false;
    }
}
