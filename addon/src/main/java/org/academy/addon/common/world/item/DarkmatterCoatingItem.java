package org.academy.addon.common.world.item;

import org.academy.addon.registry.AddonItemDataComponents;

import net.minecraft.world.item.Item;
import org.academy.addon.common.darkmatter.DarkmatterShape;
import org.academy.addon.common.darkmatter.DarkmatterShapingProfile;

public final class DarkmatterCoatingItem extends Item implements DarkmatterShapedItem {
    public DarkmatterCoatingItem(Properties properties) {
        super(DarkmatterNativeItemSupport.enchantableProperties(properties).stacksTo(1).component(
                AddonItemDataComponents.DARKMATTER_SHAPING_PROFILE.get(),
                DarkmatterShapingProfile.DEFAULT));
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
