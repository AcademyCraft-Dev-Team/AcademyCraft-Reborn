package org.academy.internal.client.gui.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.academy.api.client.gui.drawable.ColorDrawable;
import org.academy.api.client.gui.layout.Gravity;
import org.academy.api.client.gui.layout.Orientation;
import org.academy.api.client.gui.layout.SizeMode;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.widget.BlendQuadWidget;
import org.academy.api.client.gui.widget.FillWidget;
import org.academy.api.client.gui.widget.FrameLayoutWidget;
import org.academy.api.client.gui.widget.ScrollBarWidget;
import org.academy.api.client.gui.widget.ScrollPanelWidget;
import org.academy.api.client.gui.widget.TextInputWidget;
import org.academy.api.client.gui.widget.TextWidget;
import org.academy.api.client.gui.widget.ToggleButtonWidget;
import org.academy.api.client.gui.widget.WidgetContainer;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;

import java.util.Locale;
import java.util.Optional;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class DarkmatterBlockBehaviorScreen extends UiScreen {
    private static final String KEY = "screen.academy.darkmatter_shaping.block_behavior.";
    private static final int WIDTH = 284;
    private static final int HEIGHT = 346;
    private final DarkmatterShapingScreen parent;
    private final DarkmatterBlockBehavior current;
    private final BiConsumer<DarkmatterBlockBehavior, Boolean> apply;
    private TextInputWidget template;
    private TextInputWidget packageName;
    private TextInputWidget range;
    private TextInputWidget delay;
    private TextInputWidget passage;
    private TextInputWidget visibility;
    private TextWidget status;
    private int triggers;
    private DarkmatterBlockBehavior.Effect effect;
    private DarkmatterBlockBehavior.Funding funding;
    private boolean passageDeny;
    private boolean visibilityDeny;
    private boolean gravity;
    private boolean glint;
    private boolean jadeDisguise;
    private boolean realShaping;

    DarkmatterBlockBehaviorScreen(DarkmatterShapingScreen parent, DarkmatterBlockBehavior current,
                                  boolean gravity, BiConsumer<DarkmatterBlockBehavior, Boolean> apply) {
        super(Component.translatable(KEY + "title"));
        this.parent = parent;
        this.current = current;
        this.apply = apply;
        this.gravity = gravity;
        glint = current.glint();
        jadeDisguise = current.jadeDisguise();
        realShaping = current.realShaping();
        triggers = current.triggers();
        effect = current.effect();
        funding = current.funding();
        passageDeny = current.passage().denyList();
        visibilityDeny = current.visibility().denyList();
    }

    @Override
    protected void onInit() {
        var visibleHeight = Math.min(HEIGHT, Math.max(80, height - 20));
        var formHeight = visibleHeight - 38;
        var frame = new FrameLayoutWidget();
        frame.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(WIDTH + 6, visibleHeight).gravity(Gravity.CENTER));
        var background = new BlendQuadWidget();
        background.setAlpha(.58f);
        background.setLayoutParams(new FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT));
        frame.addChild("background", background);
        getRoot().addChild("behavior", frame);
        var scroll = new ScrollPanelWidget();
        scroll.setScrollSpeed(17.0f);
        scroll.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(WIDTH, formHeight));
        frame.addChild("scroll", scroll);
        if (visibleHeight < HEIGHT) {
            var scrollbar = new ScrollBarWidget(scroll, Orientation.VERTICAL);
            scrollbar.setShowBackground(true);
            scrollbar.setTrackColor(0x28000000);
            scrollbar.setThumbColor(0xB0FFFFFF);
            scrollbar.setLayoutParams(at(WIDTH, 0, 4, formHeight));
            frame.addChild("scrollbar", scrollbar);
        }
        var panel = new FrameLayoutWidget();
        panel.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(WIDTH, HEIGHT - 38));
        scroll.setContent(panel);
        label(panel, "title", 12, 9, 250);
        separator(panel, 24);
        label(panel, "real_shaping", 12, 34, 96);
        toggle(panel, "real_shaping", 110, 33, realShaping, checked -> {
            realShaping = checked;
            updateBehaviorControls(panel);
        }).setTooltipText(Component.translatable(KEY + "real_shaping_hint").getString());
        label(panel, "gravity", 147, 34, 94);
        var gravityToggle = toggle(panel, "gravity", 243, 33, gravity, checked -> gravity = checked);
        gravityToggle.setTooltipText(Component.translatable(KEY + "gravity_hint").getString());
        label(panel, "template", 12, 54, 104);
        template = field(panel, "template_input", current.template().map(Identifier::toString).orElse(""), 120, 50, 152, 96);
        hint(template, "template", "minecraft:oak_fence");
        label(panel, "package", 12, 75, 104);
        packageName = field(panel, "package_input", current.packageName().orElse(""), 120, 71, 152, 64);
        hint(packageName, "package", Component.translatable(KEY + "optional").getString());
        separator(panel, 93);
        label(panel, "range", 12, 105, 76);
        range = field(panel, "range_input", Integer.toString(current.range()), 91, 101, 39, 2);
        hint(range, "range", "");
        label(panel, "delay", 147, 105, 78);
        delay = field(panel, "delay_input", Integer.toString(current.delayTicks()), 231, 101, 41, 4);
        hint(delay, "delay", "");
        for (var trigger : DarkmatterBlockBehavior.Trigger.values()) {
            var key = trigger.name().toLowerCase(Locale.ROOT);
            var x = trigger.ordinal() % 2 == 0 ? 12 : 147;
            var y = 124 + 15 * (trigger.ordinal() / 2);
            var labelKey = trigger == DarkmatterBlockBehavior.Trigger.DELAY ? "trigger_delay" : key;
            label(panel, labelKey, x, y, 96);
            toggle(panel, key, x + 98, y - 1, (triggers & trigger.mask()) != 0,
                    checked -> triggers = checked ? triggers | trigger.mask() : triggers & ~trigger.mask())
                    .setTooltipText(Component.translatable(KEY + labelKey + "_hint").getString());
        }
        separator(panel, 185);
        status = new TextWidget("");
        status.setTextSize(6.5f);
        status.setLayoutParams(at(12, formHeight + 14, 174, 18));
        frame.addChild("status", status);
        label(panel, "effect", 12, 200, 104);
        var effectLabel = new TextWidget(effectName());
        effectLabel.setTextSize(7f);
        effectLabel.setLayoutParams(at(123, 198, 146, 14));
        var effectButton = DarkmatterShapingScreen.textButton("", 152, 18);
        effectButton.setLayoutParams(at(120, 196, 152, 18));
        effectButton.setTooltipText(Component.translatable(KEY + "effect_hint").getString());
        effectButton.setOnClickListener(_ -> {
            var values = DarkmatterBlockBehavior.Effect.values();
            effect = values[(effect.ordinal() + 1) % values.length];
            effectLabel.setText(effectName());
        });
        panel.addChild("effect_button", effectButton);
        panel.addChild("effect_label", effectLabel);
        passage = rule(panel, "passage", current.passage(), 220, value -> passageDeny = value);
        visibility = rule(panel, "visibility", current.visibility(), 241, value -> visibilityDeny = value);
        label(panel, "funding", 12, 270, 104);
        var fundingLabel = new TextWidget(fundingName());
        fundingLabel.setTextSize(7f);
        fundingLabel.setLayoutParams(at(123, 268, 146, 14));
        var fundingButton = DarkmatterShapingScreen.textButton("", 152, 18);
        fundingButton.setLayoutParams(at(120, 266, 152, 18));
        fundingButton.setTooltipText(Component.translatable(KEY + "funding_hint").getString());
        fundingButton.setOnClickListener(_ -> {
            var values = DarkmatterBlockBehavior.Funding.values();
            funding = values[(funding.ordinal() + 1) % values.length];
            fundingLabel.setText(fundingName());
        });
        panel.addChild("funding_button", fundingButton);
        panel.addChild("funding_label", fundingLabel);
        label(panel, "glint", 12, 291, 96);
        toggle(panel, "glint", 110, 290, glint, checked -> glint = checked);
        label(panel, "jade_disguise", 147, 291, 94);
        toggle(panel, "jade_disguise", 243, 290, jadeDisguise, checked -> jadeDisguise = checked);
        separator(frame, formHeight + 5);
        var button = DarkmatterShapingScreen.textButton(Component.translatable("gui.done").getString(), 80, 18);
        button.setLayoutParams(at(192, formHeight + 11, 80, 18));
        button.setOnClickListener(_ -> save());
        frame.addChild("done", button);
        updateBehaviorControls(panel);
    }

    private void updateBehaviorControls(FrameLayoutWidget panel) {
        panel.getChildren().forEach((key, widget) -> {
            if ((key.endsWith("_input") || key.endsWith("_button") || key.endsWith("_toggle"))
                    && !key.equals("real_shaping_toggle") && !key.equals("template_input")
                    && !key.equals("glint_toggle") && !key.equals("jade_disguise_toggle")) widget.setEnabled(!realShaping);
        });
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    private void save() {
        try {
            var rawTemplate = template.getText().strip();
            var templateId = rawTemplate.isEmpty() ? null : Identifier.tryParse(rawTemplate);
            if (!rawTemplate.isEmpty() && (templateId == null || BuiltInRegistries.BLOCK.getOptional(templateId)
                    .filter(block -> !(block instanceof DarkmatterConfigurableBlock) && !block.defaultBlockState().isAir()).isEmpty())) {
                status.setText(Component.translatable(KEY + "invalid_template").getString());
                return;
            }
            var name = packageName.getText().strip();
            if (realShaping) {
                if (templateId == null) {
                    status.setText(Component.translatable(KEY + "invalid_template").getString());
                    return;
                }
                apply.accept(new DarkmatterBlockBehavior(Optional.of(templateId), 1, Optional.empty(), 0, 20,
                        DarkmatterBlockBehavior.Effect.NONE, DarkmatterBlockBehavior.AccessRule.NONE,
                        DarkmatterBlockBehavior.AccessRule.ALL, DarkmatterBlockBehavior.Funding.CASTER, glint, jadeDisguise, true), false);
                onClose();
                return;
            }
            apply.accept(new DarkmatterBlockBehavior(Optional.ofNullable(templateId),
                    Integer.parseInt(range.getText().strip()), name.isEmpty() ? Optional.empty() : Optional.of(name),
                    triggers, Integer.parseInt(delay.getText().strip()), effect,
                    parseRule(passage.getText(), passageDeny), parseRule(visibility.getText(), visibilityDeny), funding,
                    glint, jadeDisguise),
                    gravity);
            onClose();
        } catch (IllegalArgumentException invalid) {
            status.setText(Component.translatable(KEY + "invalid_settings").getString());
        }
    }

    private String effectName() {
        return Component.translatable(KEY + "effect." + effect.id()).getString();
    }

    private String fundingName() {
        return Component.translatable(KEY + "funding." + funding.id()).getString();
    }

    private static DarkmatterBlockBehavior.AccessRule parseRule(String text, boolean deny) {
        var ids = Arrays.stream(text.split(",")).map(String::strip).filter(value -> !value.isEmpty())
                .map(UUID::fromString).toList();
        return new DarkmatterBlockBehavior.AccessRule(deny, ids);
    }

    private static TextInputWidget rule(FrameLayoutWidget panel, String key, DarkmatterBlockBehavior.AccessRule rule,
                                        int y, Consumer<Boolean> changed) {
        label(panel, key, 12, y + 3, 104);
        var ids = rule.members().stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(","));
        var input = field(panel, key + "_input", ids, 120, y, 115, DarkmatterBlockBehavior.AccessRule.MAX_MEMBERS * 37);
        hint(input, key, "UUID");
        toggle(panel, key, 243, y + 2, rule.denyList(), changed)
                .setTooltipText(Component.translatable(KEY + "deny_list").getString());
        return input;
    }

    private static ToggleButtonWidget toggle(FrameLayoutWidget panel, String key, int x, int y,
                                             boolean checked, Consumer<Boolean> changed) {
        var toggle = new ToggleButtonWidget();
        toggle.updateChecked(checked);
        toggle.updateTrackColors(0x50FFFFFF, 0xFF7680DE);
        toggle.setLayoutParams(at(x, y, 27, 10));
        toggle.updateOnCheckedChangeListener((_, value) -> changed.accept(value));
        panel.addChild(key + "_toggle", toggle);
        return toggle;
    }

    private static void hint(TextInputWidget field, String key, String placeholder) {
        field.setHint(placeholder);
        field.setTooltipText(Component.translatable(KEY + key + "_hint").getString());
    }

    private static void separator(FrameLayoutWidget panel, int y) {
        var rule = new FillWidget(0x55FFFFFF);
        rule.setLayoutParams(at(12, y, WIDTH - 24, 1));
        panel.addChild("rule_" + y, rule);
    }

    private static TextInputWidget field(FrameLayoutWidget panel, String key, String value,
                                         int x, int y, int width, int length) {
        var field = new TextInputWidget(length);
        field.setText(value);
        field.setTextSize(7f);
        field.setClearWhenEnter(false);
        field.setBackground(new ColorDrawable(0x40FFFFFF));
        field.setLayoutParams(at(x, y, width, 16).paddingLeft(4));
        panel.addChild(key, field);
        return field;
    }

    private static void label(FrameLayoutWidget panel, String key, int x, int y, int width) {
        var label = new TextWidget(Component.translatable(KEY + key).getString());
        label.setTextSize(7f);
        label.setLayoutParams(at(x, y, width, 10));
        panel.addChild(key, label);
    }

    private static WidgetContainer.LayoutParams at(int x, int y, int width, int height) {
        return new FrameLayoutWidget.LayoutParams().size(width, height).gravity(Gravity.TOP_LEFT).margin(x, y, 0, 0);
    }
}
