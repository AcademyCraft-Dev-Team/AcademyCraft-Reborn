package org.academy.validation;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.academy.AcademyCraft;

import java.util.List;

@JeiPlugin
public final class DiningJeiProbe implements IModPlugin {
    private static volatile IJeiRuntime runtime;

    @Override
    public Identifier getPluginUid() {
        return AcademyCraft.academy("dining_validation");
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime value) {
        runtime = value;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    static boolean ready() {
        return runtime != null;
    }

    static void show(ItemStack output) {
        var id = BuiltInRegistries.ITEM.getKey(output.getItem());
        var focus = runtime.getJeiHelpers().getFocusFactory()
                .createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, output);
        var recipes = runtime.getRecipeManager().createRecipeLookup(RecipeTypes.CRAFTING)
                .limitFocus(List.of(focus)).get().map(holder -> holder.id().identifier()).toList();
        AcademyCraft.LOGGER.info("DINING_JEI output={} visibleCraftingRecipes={}", id, recipes);
        if (recipes.stream().filter(id::equals).count() != 1) {
            throw new IllegalStateException("Expected one visible JEI crafting recipe " + id + ", got " + recipes);
        }
        runtime.getRecipesGui().show(focus);
    }
}
