package org.academy.addon.common.world.item;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import org.academy.addon.common.darkmatter.DarkmatterIntegrity;
import org.academy.addon.common.darkmatter.DarkmatterShapingProfile;
import org.academy.addon.registry.AddonItemDataComponents;
import org.academy.addon.registry.AddonItems;

public final class DarkmatterNativeItemSupport {
    public static final int ENCHANTABILITY = 25;

    private DarkmatterNativeItemSupport() {
    }

    public static Item material(Item.Properties properties) {
        return new Item(properties) {
            @Override
            public boolean isEnchantable(ItemStack stack) {
                return true;
            }

            @Override
            public int getEnchantmentValue() {
                return ENCHANTABILITY;
            }
        };
    }

    public static Item.Properties equipmentProperties(Item.Properties properties) {
        return properties.durability(Integer.MAX_VALUE).setNoRepair()
                .component(AddonItemDataComponents.DARKMATTER_INTEGRITY.get(), DarkmatterIntegrity.FULL)
                .component(AddonItemDataComponents.DARKMATTER_SHAPING_PROFILE.get(),
                        DarkmatterShapingProfile.DEFAULT);
    }

    public static Item.Properties ammunitionProperties(Item.Properties properties) {
        return properties.stacksTo(64).component(
                AddonItemDataComponents.DARKMATTER_SHAPING_PROFILE.get(),
                DarkmatterShapingProfile.DEFAULT);
    }

    public static boolean supportsEnchantment(ItemStack ignoredStack, Holder<Enchantment> enchantment,
                                              boolean vanillaResult) {
        return !enchantment.is(Enchantments.MENDING) && vanillaResult;
    }

    public static boolean isBarVisible(ItemStack stack) {
        return DarkmatterItemUtil.integrity(stack) < 0.99999f;
    }

    public static int barWidth(ItemStack stack) {
        return Math.round(13.0f * DarkmatterItemUtil.integrity(stack));
    }

    public static int barColor(ItemStack stack) {
        return Mth.hsvToRgb(DarkmatterItemUtil.integrity(stack) / 3.0f, 1.0f, 1.0f);
    }

    public static boolean isSupportedArrow(ItemStack stack) {
        return stack.getItem() instanceof ArrowItem
                || stack.is(Items.ARROW);
    }

    public static ItemStack infiniteDarkmatterArrow(ItemStack weapon) {
        var projectile = new ItemStack(AddonItems.DARKMATTER_ARROW.get());
        if (DarkmatterItemUtil.isShapedItem(weapon)) {
            DarkmatterItemUtil.setShapingProfile(
                    projectile, DarkmatterItemUtil.shapingProfile(weapon));
        }
        projectile.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
        return projectile;
    }

    public static boolean shouldCauseReequipAnimation(
            ItemStack oldStack, ItemStack newStack, boolean slotChanged
    ) {
        return slotChanged || gameplayComponentsChanged(oldStack, newStack);
    }

    public static boolean shouldCauseBlockBreakReset(ItemStack oldStack, ItemStack newStack) {
        return gameplayComponentsChanged(oldStack, newStack);
    }

    private static boolean gameplayComponentsChanged(ItemStack oldStack, ItemStack newStack) {
        if (!newStack.is(oldStack.getItem())) return true;
        var oldComparable = oldStack.copy();
        var newComparable = newStack.copy();
        oldComparable.remove(DataComponents.DAMAGE);
        newComparable.remove(DataComponents.DAMAGE);
        oldComparable.remove(AddonItemDataComponents.DARKMATTER_INTEGRITY.get());
        newComparable.remove(AddonItemDataComponents.DARKMATTER_INTEGRITY.get());
        return !ItemStack.isSameItemSameComponents(oldComparable, newComparable);
    }
}
