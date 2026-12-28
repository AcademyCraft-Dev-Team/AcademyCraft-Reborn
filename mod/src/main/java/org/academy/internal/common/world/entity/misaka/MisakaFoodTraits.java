package org.academy.internal.common.world.entity.misaka;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

public final class MisakaFoodTraits {
    public static final TagKey<Block> FORAGE_CONTAINERS =
            TagKey.create(Registries.BLOCK, AcademyCraft.academy("misaka/forage_containers"));

    private static final ResourceLocation MISAKA_TOWER_ID = AcademyCraft.academy("misaka_tower");
    private static final ResourceLocation MISAKA_TOWER_PROMAX_ID = AcademyCraft.academy("misaka_tower_promax");

    private MisakaFoodTraits() {
    }

    public static boolean isTower(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.is(org.academy.internal.common.world.item.Items.MISAKA_TOWER.get())
                || MISAKA_TOWER_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static boolean isPromax(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.is(org.academy.internal.common.world.item.Items.MISAKA_TOWER_PROMAX.get())
                || MISAKA_TOWER_PROMAX_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static boolean isFavorite(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }

        if (stack.is(Items.CAKE) || isTower(stack)) {
            return true;
        }
        var food = stack.get(DataComponents.FOOD);
        return food != null && food.nutrition() >= 8 && stack.is(ItemTags.MEAT);
    }

    public static boolean isForageConsumable(ItemStack stack) {
        if (stack.isEmpty() || isPromax(stack)) {
            return false;
        }
        return stack.is(Items.CAKE) || isTower(stack) || stack.get(DataComponents.FOOD) != null;
    }

    public static void applyTo(MisakaSisterEntity sister, ItemStack stack) {
        if (stack.is(Items.CAKE)) {
            sister.getFoodData().eat(10, 0.1f);
        } else {
            var food = stack.get(DataComponents.FOOD);
            if (food != null) {

                sister.getFoodData().eatFood(food.nutrition(), food.saturation());
            }
        }
        applyConsumeEffects(sister, stack);
    }

    private static void applyConsumeEffects(MisakaSisterEntity sister, ItemStack stack) {
        if (sister.level().isClientSide()) {
            return;
        }
        var consumable = stack.getFoodProperties(sister);
        if (consumable == null) {
            return;
        }
        for (var effect : consumable.effects()) {
            if (sister.getRandom().nextFloat() < effect.probability()) {
                sister.addEffect(new MobEffectInstance(effect.effect()));
            }
        }
    }

    public static boolean isForageContainer(@Nullable BlockEntity blockEntity) {
        return blockEntity != null && blockEntity.getBlockState().is(FORAGE_CONTAINERS);
    }
}
