package org.academy.internal.common.compatibility;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.item.MisakaEquipmentItem;
import org.academy.api.server.ability.PortableAbilityResources;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.capability.ICurioItem;

/** Optional Curios hooks, loaded only when Curios is installed. */
public final class MisakaEquipmentCuriosCompat {
    private MisakaEquipmentCuriosCompat() {
    }

    public static void register() {
        for (var item : new MisakaEquipmentItem[]{Items.CALCULATION_ASSIST_ELECTRODE.get(),
                Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get(), Items.CLOCKWORK_BANDAGE.get()}) {
            CuriosApi.registerCurio(item, new ICurioItem() {
                @Override
                public boolean canEquip(SlotContext context, ItemStack stack) {
                    return item.kind().curioSlot.equals(context.identifier());
                }
            });
        }
        for (var item : new Item[]{Items.COMPRESSED_AIR_CANISTER.get(), Items.IRON_SAND_UNIT.get()}) {
            CuriosApi.registerCurio(item, new ICurioItem() {
                @Override
                public boolean canEquip(SlotContext context, ItemStack stack) {
                    return PortableAbilityResources.CURIO_SLOT.equals(context.identifier());
                }

                @Override
                public boolean canEquipFromUse(SlotContext context, ItemStack stack) {
                    return false;
                }
            });
        }
    }
}
