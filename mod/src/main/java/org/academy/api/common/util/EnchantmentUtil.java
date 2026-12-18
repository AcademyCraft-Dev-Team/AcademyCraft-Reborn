package org.academy.api.common.util;

import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

public final class EnchantmentUtil {
    private EnchantmentUtil() {
    }

    public static boolean setEnchantmentLevel(
            RegistryAccess access,
            ItemStack stack,
            ResourceKey<Enchantment> key,
            int level
    ) {
        if (stack.isEmpty() || !EnchantmentHelper.canStoreEnchantments(stack)) return false;
        var holder = access.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
        var normalized = Math.max(0, level);
        if (stack.getEnchantmentLevel(holder) == normalized) return false;
        EnchantmentHelper.updateEnchantments(stack, enchantments -> enchantments.set(holder, normalized));
        return true;
    }
}
