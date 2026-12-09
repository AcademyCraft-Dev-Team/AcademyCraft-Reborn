package org.academy.internal.client.validation;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.widget.FrameLayoutWidget;
import org.academy.api.client.gui.widget.LinearLayoutWidget;
import org.academy.api.client.gui.widget.ScrollPanelWidget;
import org.academy.api.client.gui.widget.TextInputWidget;
import org.academy.api.client.gui.widget.Widget;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.internal.client.gui.screen.DarkmatterShapingScreen;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.PrecisionWorkModesSmoke;
import org.academy.internal.common.world.item.DarkmatterBlockItem;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

final class DarkmatterShapingFormSmoke {
    private static final String HARDNESS = "4.25", RESISTANCE = "36.75";
    private static int initialCount;
    private static boolean propertiesEdited;

    private DarkmatterShapingFormSmoke() {}

    static void prepare(ServerPlayer player) {
        PrecisionWorkModesSmoke.prepareShaping(player);
        initialCount = matchingItems(player);
    }

    static boolean advance(Minecraft client, int phase) {
        if (phase == 1) {
            if (!AbilitySystemClient.canUseSkill(Skills.DARKMATTER_SHAPING.get())) return false;
            var key = new KeyEvent(InputConstants.KEY_U, 0, 0);
            InputSystem.handleKey(InputConstants.PRESS, key, new CallbackInfo("shapingForm", true));
            InputSystem.handleKey(InputConstants.RELEASE, key, new CallbackInfo("shapingForm", true));
            require(client.gui.screen() instanceof DarkmatterShapingScreen, "Skill key did not open the shaping screen");
            return true;
        }
        if (!(client.gui.screen() instanceof DarkmatterShapingScreen screen)) {
            if (phase == 4 && client.gui.screen() instanceof UiScreen editor) {
                var frame = (FrameLayoutWidget) editor.getRoot().getChildren().get("behavior");
                var scroll = (ScrollPanelWidget) frame.getChildren().get("scroll");
                var form = (FrameLayoutWidget) scroll.getContent();
                var glint = form.getChildren().get("glint_toggle");
                if (glint.getWidth() <= 0) return false;
                scroll.scrollToEnd();
                if (!scroll.isMouseOver(centerX(glint), centerY(glint))) return false;
                click(editor, glint);
                click(editor, form.getChildren().get("jade_disguise_toggle"));
                click(editor, frame.getChildren().get("done"));
                propertiesEdited = true;
            }
            return false;
        }
        var panel = (FrameLayoutWidget) screen.getRoot().getChildren().get("darkmatter_shaping");
        var children = panel.getChildren();
        var scroll = (ScrollPanelWidget) children.get("shape_scroll");
        if (phase == 2) {
            if (scroll.getWidth() <= 0 || scroll.getMaxScroll() <= 0) return false;
            require(screen.mouseScrolled(centerX(scroll), centerY(scroll), 0, -20), "Shape list rejected scrolling");
            return true;
        }
        if (phase == 3) {
            var shapes = (LinearLayoutWidget) scroll.getContent();
            var block = shapes.getChildren().get("shape_" + DarkmatterShape.BLOCK.ordinal());
            if (!scroll.isMouseOver(centerX(block), centerY(block))) return false;
            click(screen, block);
            require(block.isSelected(), "Block was not selected");
            return true;
        }
        if (phase == 4) {
            if (!propertiesEdited) {
                click(screen, children.get("block_behavior"));
                return false;
            }
            var hardness = (TextInputWidget) children.get("block_hardness_input");
            var resistance = (TextInputWidget) children.get("block_resistance_input");
            if (hardness.getWidth() <= 0 || resistance.getWidth() <= 0) return false;
            type(screen, hardness, HARDNESS);
            type(screen, resistance, RESISTANCE);
            require(resistance.isFocused(), "Resistance lost focus before the direct click");
            click(screen, children.get("create"));
            return true;
        }
        return false;
    }

    private static double centerX(Widget widget) { return widget.getAbsoluteX() + widget.getWidth() / 2.0; }
    private static double centerY(Widget widget) { return widget.getAbsoluteY() + widget.getHeight() / 2.0; }

    private static void click(UiScreen screen, Widget widget) {
        var event = new MouseButtonEvent(centerX(widget), centerY(widget), new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        screen.mouseMoved(event.x(), event.y());
        require(screen.mouseClicked(event, false), "Mouse press rejected by " + widget.getName());
        screen.mouseReleased(event);
    }

    private static void type(DarkmatterShapingScreen screen, TextInputWidget field, String value) {
        click(screen, field);
        require(field.isFocused(), "Input did not gain focus");
        require(screen.keyPressed(new KeyEvent(InputConstants.KEY_A, 0, InputConstants.MOD_CONTROL)), "Select all failed");
        for (int codePoint : value.codePoints().toArray()) {
            require(screen.charTyped(new CharacterEvent(codePoint)), "Character rejected by " + field.getName());
        }
        require(field.getText().equals(value), "Expected " + value + ", saw " + field.getText());
    }

    private static int matchingItems(ServerPlayer player) {
        int result = 0;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var item = inventory.getItem(slot);
            if (!(item.getItem() instanceof DarkmatterBlockItem)) continue;
            var profile = DarkmatterBlockItem.profile(item);
            if (profile.hardness() == Float.parseFloat(HARDNESS) && profile.explosionResistance() == Float.parseFloat(RESISTANCE)
                    && profile.behavior().glint() && !profile.behavior().jadeDisguise()) {
                result += item.getCount();
            }
        }
        return result;
    }

    static void verify(ServerPlayer player, Map<String, Object> report) {
        int finalCount = matchingItems(player);
        require(finalCount == initialCount + 1, "Expected exactly one new server item with " + HARDNESS + "/" + RESISTANCE);
        report.put("shaping_form", Map.of("shortcut", "U", "entered_hardness", HARDNESS, "entered_resistance", RESISTANCE,
                "submitted_with_resistance_focused", true, "server_matching_items_before", initialCount,
                "server_matching_items_after", finalCount));
    }

    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
}
