package org.academy.addon.common.world.item;

import net.minecraft.core.Holder;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import org.academy.addon.common.darkmatter.DarkmatterShape;

public final class DarkmatterArmorItem extends ArmorItem implements DarkmatterShapedItem {
    public DarkmatterArmorItem(Type type, Properties properties) {
        super(DarkmatterArmorMaterial.INSTANCE, type, DarkmatterNativeItemSupport.equipmentProperties(properties));
    }

    @Override
    public ItemAttributeModifiers getDefaultAttributeModifiers(ItemStack stack) {
        return DarkmatterItemUtil.isOperational(stack) ? super.getDefaultAttributeModifiers(stack) : ItemAttributeModifiers.EMPTY;
    }

    @Override
    public int getEnchantmentValue() {
        return DarkmatterNativeItemSupport.ENCHANTABILITY;
    }

    @Override
    public DarkmatterShape darkmatterShape() {
        return DarkmatterShape.ARMOR;
    }

    @Override
    public boolean isRepairable(ItemStack stack) {
        return false;
    }

    @Override
    public float getXpRepairRatio(ItemStack stack) {
        return 0.0f;
    }

    @Override
    public boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment) {
        return !enchantment.is(Enchantments.MENDING)
                && super.supportsEnchantment(stack, enchantment);
    }

    @Override
    public boolean canGrindstoneRepair(ItemStack stack) {
        return false;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return DarkmatterNativeItemSupport.isBarVisible(stack);
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return DarkmatterNativeItemSupport.barWidth(stack);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return DarkmatterNativeItemSupport.barColor(stack);
    }

    @Override
    public boolean shouldCauseReequipAnimation(
            ItemStack oldStack, ItemStack newStack, boolean slotChanged
    ) {
        return DarkmatterNativeItemSupport.shouldCauseReequipAnimation(
                oldStack, newStack, slotChanged);
    }

    @Override
    public boolean shouldCauseBlockBreakReset(ItemStack oldStack, ItemStack newStack) {
        return DarkmatterNativeItemSupport.shouldCauseBlockBreakReset(oldStack, newStack);
    }
}
