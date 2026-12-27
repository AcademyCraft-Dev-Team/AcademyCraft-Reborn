package org.academy.addon.common.world.item.crafting;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import org.academy.addon.common.world.item.DarkmatterItemUtil;
import org.academy.addon.registry.AddonItemDataComponents;
import org.academy.addon.registry.AddonItems;
import org.academy.addon.registry.AddonRecipeSerializers;
import org.jspecify.annotations.Nullable;

public final class DarkmatterCoatingRecipe extends CustomRecipe {
    public DarkmatterCoatingRecipe() {
        super(CraftingBookCategory.MISC);
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return findInputs(input) != null;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        var inputs = findInputs(input);
        if (inputs == null) return ItemStack.EMPTY;
        var result = inputs.target.copyWithCount(1);
        result.set(AddonItemDataComponents.DARKMATTER_COATING_PROFILE.get(),
                DarkmatterItemUtil.shapingProfile(inputs.coating));
        return result;
    }

    private static @Nullable Inputs findInputs(CraftingInput input) {
        var coating = ItemStack.EMPTY;
        var target = ItemStack.EMPTY;
        for (var slot = 0; slot < input.size(); slot++) {
            var stack = input.getItem(slot);
            if (stack.isEmpty()) continue;
            if (stack.is(AddonItems.DARKMATTER_COATING.get())) {
                if (!coating.isEmpty()) return null;
                coating = stack;
            } else {
                if (!target.isEmpty()) return null;
                target = stack;
            }
        }
        return coating.isEmpty() || target.isEmpty() ? null : new Inputs(coating, target);
    }

    @Override
    public RecipeSerializer<? extends CustomRecipe> getSerializer() {
        return AddonRecipeSerializers.DARKMATTER_COATING.get();
    }

    private record Inputs(ItemStack coating, ItemStack target) {
    }
}
