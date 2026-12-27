package org.academy.internal.common.compatibility;

import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.placement.HorizontalAlignment;
import mezz.jei.api.gui.placement.VerticalAlignment;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.AbstractRecipeCategory;
import mezz.jei.api.recipe.RecipeType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.material.Fluids;
import org.academy.internal.common.world.level.material.ImagPhaseItemFusion;

public final class ImagPhaseFusionRecipeCategory
        extends AbstractRecipeCategory<ImagPhaseItemFusion.DisplayRecipe> {
    public static final RecipeType<ImagPhaseItemFusion.DisplayRecipe> TYPE = new RecipeType<>(
            AcademyCraft.academy("imag_phase_fusion"),
            ImagPhaseItemFusion.DisplayRecipe.class
    );

    public ImagPhaseFusionRecipeCategory(IGuiHelper guiHelper) {
        super(
                TYPE,
                Component.translatable("jei.academy.imag_phase_fusion"),
                guiHelper.createDrawableItemLike(Items.IMAG_PHASE_UNIT.get()),
                130,
                44
        );
    }

    @Override
    public void setRecipe(
            IRecipeLayoutBuilder builder,
            ImagPhaseItemFusion.DisplayRecipe recipe,
            IFocusGroup focuses
    ) {
        builder.addInputSlot(3, 7)
                .setStandardSlotBackground()
                .addItemStack(recipe.input());
        builder.addSlot(RecipeIngredientRole.CATALYST, 36, 7)
                .setStandardSlotBackground()
                .setFluidRenderer(1_000, true, 16, 16)
                .addFluidStack(Fluids.IMAG_PHASE.get(), 1_000);
        builder.addOutputSlot(108, 7)
                .setOutputSlotBackground()
                .addItemStack(recipe.output());
    }

    @Override
    public void createRecipeExtras(
            IRecipeExtrasBuilder builder,
            ImagPhaseItemFusion.DisplayRecipe recipe,
            IFocusGroup focuses
    ) {
        builder.addRecipeArrowWidget().setPosition(73, 7);
        builder.addText(
                        Component.translatable(
                                "jei.academy.imag_phase_fusion.time",
                                recipe.intervalTicks()
                        ),
                        68,
                        11
                )
                .setPosition(55, 31)
                .setTextAlignment(HorizontalAlignment.CENTER)
                .setTextAlignment(VerticalAlignment.CENTER)
                .setColor(0xFF9AA7B0);
    }

    @Override
    public ResourceLocation getRegistryName(ImagPhaseItemFusion.DisplayRecipe recipe) {
        return recipe.id();
    }
}
