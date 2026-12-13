package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTabs;
import org.academy.AcademyCraft;

import java.util.List;

final class DiningCreativeTab {
    static void open(Minecraft mc) {
        var screen = new CreativeModeInventoryScreen(mc.player, mc.level.enabledFeatures(), false);
        mc.gui.setScreen(screen);
        var academy = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(Identifier.parse("academy:all"));
        if (academy == null || !CreativeModeTabs.tabs().contains(academy)) {
            throw new IllegalStateException("Missing visible academy:all tab");
        }
        var click = new MouseButtonInfo(0, 0);
        while (!screen.getCurrentPage().getVisibleTabs().contains(academy)) {
            var previous = screen.getCurrentPage();
            var next = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(button -> button.getMessage().getString().equals(">")).findFirst().orElseThrow();
            next.onPress(new MouseButtonEvent(0, 0, click));
            if (previous == screen.getCurrentPage()) throw new IllegalStateException("Cannot reach academy:all");
        }
        var page = screen.getCurrentPage();
        int x = screen.getLeftPos() + page.getColumn(academy) * 27 + 13;
        int y = screen.getTopPos() + (page.isTop(academy) ? -16 : screen.getImageHeight() + 14);
        screen.mouseReleased(new MouseButtonEvent(x, y, click));
        for (var id : List.of(DiningScene.KEY, DiningScene.PRISM, DiningScene.TABLE)) {
            var item = DiningScene.stack(id).getItem();
            boolean present = screen.getMenu().items.stream().anyMatch(stack -> stack.is(item));
            boolean searchable = CreativeModeTabs.searchTab().getDisplayItems().stream().anyMatch(stack -> stack.is(item));
            AcademyCraft.LOGGER.info("DINING_CREATIVE item={} academy:all={} search={}", id, present, searchable);
            if (!present || !searchable) throw new IllegalStateException("Missing creative entry: " + id);
        }
        // The add-on appends its entries after the base mod's generated list.
        screen.mouseScrolled(x, y, 0, -1000);
    }
}
