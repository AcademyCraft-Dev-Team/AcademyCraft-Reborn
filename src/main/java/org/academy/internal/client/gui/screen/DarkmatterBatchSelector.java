package org.academy.internal.client.gui.screen;

import net.minecraft.network.chat.Component;
import org.academy.api.client.gui.layout.Gravity;
import org.academy.api.client.gui.widget.ButtonWidget;
import org.academy.api.client.gui.widget.FrameLayoutWidget;
import org.academy.api.client.gui.widget.TextInputWidget;
import org.academy.api.client.gui.widget.TextWidget;
import org.academy.internal.client.gui.chrome.SkillGuiTokens;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;

final class DarkmatterBatchSelector extends FrameLayoutWidget {
    static final int WIDTH = 102;
    private static final int MAX = DarkmatterShaping.MAX_BATCHES;
    // Keep an extra digit so pasting 123 cannot silently submit 12 batches.
    private final TextInputWidget input = new TextInputWidget(3);
    private final ButtonWidget minus = DarkmatterShapingScreen.textButton("-", 16, 16);
    private final ButtonWidget plus = DarkmatterShapingScreen.textButton("+", 16, 16);

    DarkmatterBatchSelector(String value, Runnable changed) {
        var label = new TextWidget(Component.translatable("screen.academy.darkmatter_shaping.batches").getString());
        label.setTextSize(SkillGuiTokens.FONT_BODY);
        label.setGravity(Gravity.CENTER_RIGHT);
        label.setTextColor(SkillGuiTokens.TEXT_SECONDARY);
        label.setLayoutParams(new LayoutParams().size(36, 16).gravity(Gravity.CENTER_LEFT));
        addChild("label", label);
        minus.setLayoutParams(new LayoutParams().size(16, 16).gravity(Gravity.CENTER_LEFT).marginLeft(40));
        minus.setOnClickListener(_ -> step(-1));
        addChild("minus", minus);
        input.setText(value);
        input.setTextSize(SkillGuiTokens.FONT_BODY);
        input.setGravity(Gravity.CENTER);
        input.setClearWhenEnter(false);
        input.setBackground(SkillGuiTokens.inputDrawable());
        input.setTooltipText("1 - " + MAX);
        input.setInputValidator(text -> text.chars().allMatch(c -> c >= '0' && c <= '9'));
        input.setLayoutParams(new LayoutParams().size(26, 16).gravity(Gravity.CENTER_LEFT).marginLeft(58));
        input.setOnTextChanged(_ -> changed.run());
        addChild("count", input);
        plus.setLayoutParams(new LayoutParams().size(16, 16).gravity(Gravity.CENTER_RIGHT));
        plus.setOnClickListener(_ -> step(1));
        addChild("plus", plus);
    }

    String text() {
        return input.getText();
    }

    int batches() {
        return parse(text());
    }

    static int parse(String text) {
        if (text.isEmpty() || text.length() > 2 || !text.chars().allMatch(c -> c >= '0' && c <= '9')) return 0;
        return Integer.parseInt(text);
    }

    boolean valid() {
        return batches() >= 1 && batches() <= MAX;
    }

    void refresh(boolean pending) {
        input.setEnabled(!pending);
        input.setTextColor(valid() ? SkillGuiTokens.TEXT_PRIMARY : SkillGuiTokens.SEMANTIC_WARN);
        minus.setEnabled(!pending && batches() > 1);
        plus.setEnabled(!pending && batches() < MAX);
        minus.setAlpha(minus.isEnabled() ? 1.0f : 0.34f);
        plus.setAlpha(plus.isEnabled() ? 1.0f : 0.34f);
    }

    private void step(int delta) {
        input.setText(Integer.toString(Math.clamp(batches() + delta, 1, MAX)));
    }
}
