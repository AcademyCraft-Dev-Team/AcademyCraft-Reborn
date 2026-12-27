package org.academy.addon.common.world.item;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;

import java.util.List;

final class DarkmatterBlockTransformer {
    private static final List<Item> TOOLS = List.of(
            Items.NETHERITE_AXE, Items.NETHERITE_SHOVEL, Items.NETHERITE_HOE);

    private DarkmatterBlockTransformer() {
    }

    static InteractionResult useOn(UseOnContext context) {
        for (var tool : TOOLS) {
            var result = tool.useOn(context);
            if (result.consumesAction()) return result;
        }
        return InteractionResult.PASS;
    }
}
