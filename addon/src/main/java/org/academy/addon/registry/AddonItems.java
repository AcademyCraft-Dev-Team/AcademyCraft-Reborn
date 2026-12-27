package org.academy.addon.registry;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TridentItem;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.addon.common.world.item.*;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);

    public static final DeferredHolder<Item, Item> DARKMATTER =
            ITEMS.registerItem("darkmatter", DarkmatterNativeItemSupport::material);
    public static final DeferredHolder<Item, DarkmatterCoatingItem> DARKMATTER_COATING =
            ITEMS.registerItem("darkmatter_coating", DarkmatterCoatingItem::new);
    public static final DeferredHolder<Item, DarkmatterBlockItem> DARKMATTER_BLOCK =
            ITEMS.registerItem("darkmatter_block", properties -> new DarkmatterBlockItem(
                    AddonBlocks.DARKMATTER_BLOCK.get(), properties));
    public static final DeferredHolder<Item, DarkmatterToolItem> DARKMATTER_TOOL =
            ITEMS.registerItem("darkmatter_tool", properties -> new DarkmatterToolItem(
                    properties.attributes(DiggerItem.createAttributes(Tiers.NETHERITE, 8.0f, -2.4f))
                            .component(DataComponents.TOOL, Tiers.NETHERITE.createToolProperties(DarkmatterToolItem.EFFECTIVE_BLOCKS))));
    public static final DeferredHolder<Item, DarkmatterSwordItem> DARKMATTER_SWORD =
            ITEMS.registerItem("darkmatter_sword", properties -> new DarkmatterSwordItem(
                    properties.attributes(SwordItem.createAttributes(Tiers.NETHERITE, 5.0f, -2.4f))
                            .component(DataComponents.TOOL, SwordItem.createToolProperties())));
    public static final DeferredHolder<Item, DarkmatterSpearItem> DARKMATTER_SPEAR =
            ITEMS.registerItem("darkmatter_spear", DarkmatterSpearItem::new);
    public static final DeferredHolder<Item, DarkmatterTridentItem> DARKMATTER_TRIDENT =
            ITEMS.registerItem("darkmatter_trident", properties -> new DarkmatterTridentItem(
                    properties.attributes(TridentItem.createAttributes())
                            .component(DataComponents.TOOL, TridentItem.createToolProperties())));
    public static final DeferredHolder<Item, DarkmatterBowItem> DARKMATTER_BOW =
            ITEMS.registerItem("darkmatter_bow", DarkmatterBowItem::new);
    public static final DeferredHolder<Item, DarkmatterCrossbowItem> DARKMATTER_CROSSBOW =
            ITEMS.registerItem("darkmatter_crossbow", DarkmatterCrossbowItem::new);
    public static final DeferredHolder<Item, DarkmatterMaceItem> DARKMATTER_MACE =
            ITEMS.registerItem("darkmatter_mace", properties -> new DarkmatterMaceItem(
                    properties.attributes(MaceItem.createAttributes())
                            .component(DataComponents.TOOL, MaceItem.createToolProperties())));
    public static final DeferredHolder<Item, DarkmatterArrowItem> DARKMATTER_ARROW =
            ITEMS.registerItem("darkmatter_arrow", DarkmatterArrowItem::new);
    public static final DeferredHolder<Item, Item> DARKMATTER_FEATHER =
            ITEMS.registerItem("darkmatter_feather", DarkmatterNativeItemSupport::material);
    public static final DeferredHolder<Item, DarkmatterArmorItem> DARK_MATTER_HELMET =
            ITEMS.registerItem("dark_matter_helmet", properties -> new DarkmatterArmorItem(
                    ArmorItem.Type.HELMET, properties));
    public static final DeferredHolder<Item, DarkmatterArmorItem> DARK_MATTER_CHESTPLATE =
            ITEMS.registerItem("dark_matter_chestplate", properties -> new DarkmatterArmorItem(
                    ArmorItem.Type.CHESTPLATE, properties));
    public static final DeferredHolder<Item, DarkmatterArmorItem> DARK_MATTER_LEGGINGS =
            ITEMS.registerItem("dark_matter_leggings", properties -> new DarkmatterArmorItem(
                    ArmorItem.Type.LEGGINGS, properties));
    public static final DeferredHolder<Item, DarkmatterArmorItem> DARK_MATTER_BOOTS =
            ITEMS.registerItem("dark_matter_boots", properties -> new DarkmatterArmorItem(
                    ArmorItem.Type.BOOTS, properties));

    private AddonItems() {
    }
}
