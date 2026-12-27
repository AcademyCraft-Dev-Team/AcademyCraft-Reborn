package org.academy.addon.registry;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.addon.common.world.item.crafting.DarkmatterCoatingRecipe;
import org.academy.addon.common.world.item.crafting.DarkmatterDuplicationRecipe;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonRecipeSerializers {
    public static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, MOD_ID);

    static final StreamCodec<RegistryFriendlyByteBuf, DarkmatterDuplicationRecipe>
            DARKMATTER_DUPLICATION_STREAM_CODEC = StreamCodec.of(
            (unused, unused2) -> {
            },
            unused -> new DarkmatterDuplicationRecipe()
    );

    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<DarkmatterDuplicationRecipe>>
            DARKMATTER_DUPLICATION = RECIPE_SERIALIZERS.register("darkmatter_duplication", () ->
            new Serializer<>(
                    MapCodec.unit(DarkmatterDuplicationRecipe::new),
                    DARKMATTER_DUPLICATION_STREAM_CODEC
            ));

    static final StreamCodec<RegistryFriendlyByteBuf, DarkmatterCoatingRecipe>
            DARKMATTER_COATING_STREAM_CODEC = StreamCodec.of(
            (unused, unused2) -> {
            },
            unused -> new DarkmatterCoatingRecipe()
    );

    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<DarkmatterCoatingRecipe>>
            DARKMATTER_COATING = RECIPE_SERIALIZERS.register("darkmatter_coating", () ->
            new Serializer<>(
                    MapCodec.unit(DarkmatterCoatingRecipe::new),
                    DARKMATTER_COATING_STREAM_CODEC
            ));

    private record Serializer<T extends Recipe<?>>(MapCodec<T> codec,
                                                   StreamCodec<RegistryFriendlyByteBuf, T> streamCodec)
            implements RecipeSerializer<T> {
    }

    private AddonRecipeSerializers() {
    }
}
