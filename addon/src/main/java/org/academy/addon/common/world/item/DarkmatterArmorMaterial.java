package org.academy.addon.common.world.item;

import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.AcademyCraft;

import java.util.EnumMap;
import java.util.List;

public final class DarkmatterArmorMaterial {
    public static final TagKey<Item> REPAIR_INGREDIENT = TagKey.create(
            Registries.ITEM, AcademyCraft.academy("repairs_dark_matter_armor"));
    public static final DeferredRegister<ArmorMaterial> MATERIALS = DeferredRegister.create(
            Registries.ARMOR_MATERIAL, AcademyCraft.MOD_ID);
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> INSTANCE =
            MATERIALS.register("dark_matter", DarkmatterArmorMaterial::create);

    private DarkmatterArmorMaterial() {
    }

    private static ArmorMaterial create() {
        var defense = new EnumMap<ArmorItem.Type, Integer>(ArmorItem.Type.class);
        defense.put(ArmorItem.Type.HELMET, 3);
        defense.put(ArmorItem.Type.CHESTPLATE, 8);
        defense.put(ArmorItem.Type.LEGGINGS, 6);
        defense.put(ArmorItem.Type.BOOTS, 3);
        defense.put(ArmorItem.Type.BODY, 8);
        return new ArmorMaterial(
                defense, DarkmatterNativeItemSupport.ENCHANTABILITY, SoundEvents.ARMOR_EQUIP_NETHERITE,
                () -> Ingredient.of(REPAIR_INGREDIENT),
                List.of(new ArmorMaterial.Layer(AcademyCraft.academy("dark_matter"))),
                3.0f, 0.1f
        );
    }
}
