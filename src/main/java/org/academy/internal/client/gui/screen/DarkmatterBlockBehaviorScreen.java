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
import org.academy.api.client.gui.widget.FillWidget;
import org.academy.api.client.gui.widget.FrameLayoutWidget;
import org.academy.api.client.gui.widget.ScrollBarWidget;
import org.academy.api.client.gui.widget.ScrollPanelWidget;
import org.academy.api.client.gui.widget.TextInputWidget;
import org.academy.api.client.gui.widget.TextWidget;
import org.academy.api.client.gui.widget.ToggleButtonWidget;
import org.academy.api.client.gui.widget.WidgetContainer;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.internal.client.gui.chrome.SkillGuiTokens;
import org.academy.internal.client.gui.chrome.TerminalFrameWidget;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;

import java.util.Locale;
import java.util.Optional;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class DarkmatterBlockBehaviorScreen extends UiScreen {
    private static final String KEY = "screen.academy.darkmatter_shaping.block_behavior.";
    private static final int MAX_CONTENT_WIDTH = 284;
    private static final int FOOTER_HEIGHT = 38;
    private static final int TOGGLE_WIDTH = 22;

    record BehaviorLayout(
            int frameWidth,
            int visibleHeight,
            int scrollWidth,
            int formHeight,
            int contentHeight,
            boolean twoColumns,
            int pad,
            int col1X,
            int col2X,
            int colWidth,
            int labelWidth,
            int controlX,
            int controlWidth,
            int toggleRightX,
            int glintToggleX,
            int jadeToggleX
    ) {}

    static BehaviorLayout computeLayout(int screenW, int screenH) {
        int marginX = screenW < 300 ? 6 : 12;
        int marginY = screenH < 200 ? 6 : 12;
        int availW = Math.max(120, screenW - marginX * 2);
        int availH = Math.max(96, screenH - marginY * 2);
        int frameWidth = Math.min(MAX_CONTENT_WIDTH + 8, availW);
        int scrollWidth = Math.max(100, frameWidth - 8);
        boolean twoColumns = scrollWidth >= 252;
        int pad = twoColumns ? 10 : 8;
        int colGap = 8;
        int colWidth = twoColumns ? (scrollWidth - pad * 2 - colGap) / 2 : (scrollWidth - pad * 2);
        int col1X = pad;
        int col2X = twoColumns ? pad + colWidth + colGap : pad;
        int labelWidth = twoColumns ? Math.min(104, scrollWidth * 38 / 100) : Math.max(52, scrollWidth * 36 / 100);
        int controlX = pad + labelWidth + 4;
        int controlWidth = Math.max(48, scrollWidth - pad - controlX);
        int toggleRightX = scrollWidth - pad - TOGGLE_WIDTH;
        int glintToggleX = twoColumns ? col1X + colWidth - TOGGLE_WIDTH : toggleRightX;
        int jadeToggleX = twoColumns ? col2X + colWidth - TOGGLE_WIDTH : toggleRightX;
        int triggerCount = DarkmatterBlockBehavior.Trigger.values().length;
        int triggerRows = twoColumns ? (triggerCount + 1) / 2 : triggerCount;
        // Compute total form height matching the builder below
        int y = 32;
        y += twoColumns ? 18 : 34; // real_shaping + gravity
        y += 20 + 22; // template + package
        y += 8; // separator
        y += twoColumns ? 22 : 40; // range + delay
        y += triggerRows * 16 + 8; // triggers + separator
        y += 22 + 22 + 24 + 22; // effect + passage + visibility + funding
        y += twoColumns ? 20 : 36; // glint + jade_disguise
        int contentHeight = y + 8;
        int visibleHeight = Math.min(contentHeight + FOOTER_HEIGHT, availH);
        int formHeight = Math.max(40, visibleHeight - FOOTER_HEIGHT);
        return new BehaviorLayout(
                frameWidth, visibleHeight, scrollWidth, formHeight, contentHeight,
                twoColumns, pad, col1X, col2X, colWidth, labelWidth,
                controlX, controlWidth, toggleRightX, glintToggleX, jadeToggleX
        );
    }
    private final DarkmatterShapingScreen parent;
    private final DarkmatterBlockBehavior current;
    private final BiConsumer<DarkmatterBlockBehavior, Boolean> apply;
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
        var lo = computeLayout(width, height);
        int frameWidth = lo.frameWidth();
        int visibleHeight = lo.visibleHeight();
        int scrollWidth = lo.scrollWidth();
        int formHeight = lo.formHeight();
        int pad = lo.pad();
        int col1X = lo.col1X();
        int col2X = lo.col2X();
        int colW = lo.colWidth();
        int labelW = lo.labelWidth();
        int ctrlX = lo.controlX();
        int ctrlW = lo.controlWidth();

        var frame = new FrameLayoutWidget();
        frame.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(frameWidth, visibleHeight).gravity(Gravity.CENTER));
        var background = new TerminalFrameWidget();
        background.setLayoutParams(new FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT));
        frame.addChild("background", background);
        getRoot().addChild("behavior", frame);
        var scroll = new ScrollPanelWidget();
        scroll.setScrollSpeed(17.0f);
        scroll.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(scrollWidth, formHeight));
        frame.addChild("scroll", scroll);

        var panel = new FrameLayoutWidget();
        var accent = new FillWidget(SkillGuiTokens.ACCENT_DARKMATTER);
        accent.setLayoutParams(at(pad, 7, 2, 10));
        panel.addChild("title_accent", accent);
        label(panel, "title", pad + 6, 7, Math.max(40, scrollWidth - pad * 2 - 6));
        separator(panel, 24, scrollWidth, pad);

        int y = 32;
        if (lo.twoColumns()) {
            label(panel, "real_shaping", col1X, y + 1, Math.max(24, colW - TOGGLE_WIDTH - 4));
            toggle(panel, "real_shaping", col1X + colW - TOGGLE_WIDTH, y, realShaping, checked -> {
                realShaping = checked;
                updateBehaviorControls(panel);
            }).setTooltipText(Component.translatable(KEY + "real_shaping_hint").getString());
            label(panel, "gravity", col2X, y + 1, Math.max(24, colW - TOGGLE_WIDTH - 4));
            toggle(panel, "gravity", col2X + colW - TOGGLE_WIDTH, y, gravity, checked -> gravity = checked)
                    .setTooltipText(Component.translatable(KEY + "gravity_hint").getString());
            y += 18;
        } else {
            label(panel, "real_shaping", pad, y + 1, Math.max(24, lo.toggleRightX() - pad - 4));
            toggle(panel, "real_shaping", lo.toggleRightX(), y, realShaping, checked -> {
                realShaping = checked;
                updateBehaviorControls(panel);
            }).setTooltipText(Component.translatable(KEY + "real_shaping_hint").getString());
            y += 16;
            label(panel, "gravity", pad, y + 1, Math.max(24, lo.toggleRightX() - pad - 4));
            toggle(panel, "gravity", lo.toggleRightX(), y, gravity, checked -> gravity = checked)
                    .setTooltipText(Component.translatable(KEY + "gravity_hint").getString());
            y += 18;
        }

        label(panel, "template", pad, y + 3, labelW);
        var template = field(panel, "template_input", current.template().map(Identifier::toString).orElse(""), ctrlX, y, ctrlW, 96);
        hint(template, "template", "minecraft:oak_fence");
        y += 20;
        label(panel, "package", pad, y + 3, labelW);
        var packageName = field(panel, "package_input", current.packageName().orElse(""), ctrlX, y, ctrlW, 64);
        hint(packageName, "package", Component.translatable(KEY + "optional").getString());
        y += 22;
        separator(panel, y, scrollWidth, pad);
        y += 8;

        TextInputWidget range;
        TextInputWidget delay;
        if (lo.twoColumns()) {
            int numW = Math.min(42, Math.max(32, colW / 3));
            label(panel, "range", col1X, y + 3, Math.max(20, colW - numW - 4));
            range = field(panel, "range_input", Integer.toString(current.range()), col1X + colW - numW, y, numW, 2);
            hint(range, "range", "");
            label(panel, "delay", col2X, y + 3, Math.max(20, colW - numW - 4));
            delay = field(panel, "delay_input", Integer.toString(current.delayTicks()), col2X + colW - numW, y, numW, 4);
            hint(delay, "delay", "");
            y += 22;
        } else {
            label(panel, "range", pad, y + 3, labelW);
            range = field(panel, "range_input", Integer.toString(current.range()), ctrlX, y, Math.min(54, ctrlW), 2);
            hint(range, "range", "");
            y += 20;
            label(panel, "delay", pad, y + 3, labelW);
            delay = field(panel, "delay_input", Integer.toString(current.delayTicks()), ctrlX, y, Math.min(54, ctrlW), 4);
            hint(delay, "delay", "");
            y += 20;
        }

        var triggersList = DarkmatterBlockBehavior.Trigger.values();
        for (var trigger : triggersList) {
            var key = trigger.name().toLowerCase(Locale.ROOT);
            var labelKey = trigger == DarkmatterBlockBehavior.Trigger.DELAY ? "trigger_delay" : key;
            if (lo.twoColumns()) {
                int tx = trigger.ordinal() % 2 == 0 ? col1X : col2X;
                int ty = y + 16 * (trigger.ordinal() / 2);
                label(panel, labelKey, tx, ty + 1, Math.max(24, colW - TOGGLE_WIDTH - 4));
                toggle(panel, key, tx + colW - TOGGLE_WIDTH, ty, (triggers & trigger.mask()) != 0,
                        checked -> triggers = checked ? triggers | trigger.mask() : triggers & ~trigger.mask())
                        .setTooltipText(Component.translatable(KEY + labelKey + "_hint").getString());
            } else {
                int ty = y + 16 * trigger.ordinal();
                label(panel, labelKey, pad, ty + 1, Math.max(24, lo.toggleRightX() - pad - 4));
                toggle(panel, key, lo.toggleRightX(), ty, (triggers & trigger.mask()) != 0,
                        checked -> triggers = checked ? triggers | trigger.mask() : triggers & ~trigger.mask())
                        .setTooltipText(Component.translatable(KEY + labelKey + "_hint").getString());
            }
        }
        y += (lo.twoColumns() ? (triggersList.length + 1) / 2 : triggersList.length) * 16 + 4;
        separator(panel, y, scrollWidth, pad);
        y += 8;

        label(panel, "effect", pad, y + 3, labelW);
        var effectLabel = new TextWidget(effectName());
        effectLabel.setTextSize(SkillGuiTokens.FONT_BODY);
        effectLabel.setGravity(Gravity.CENTER_LEFT);
        effectLabel.setLayoutParams(at(ctrlX + 4, y + 2, Math.max(24, ctrlW - 8), 14));
        var effectButton = DarkmatterShapingScreen.textButton("", ctrlW, 18);
        effectButton.setLayoutParams(at(ctrlX, y, ctrlW, 18));
        effectButton.setTooltipText(Component.translatable(KEY + "effect_hint").getString());
        effectButton.setOnClickListener(_ -> {
            var values = DarkmatterBlockBehavior.Effect.values();
            effect = values[(effect.ordinal() + 1) % values.length];
            effectLabel.setText(effectName());
        });
        panel.addChild("effect_button", effectButton);
        panel.addChild("effect_label", effectLabel);
        y += 22;

        var passage = rule(panel, "passage", current.passage(), y, pad, labelW, ctrlX, lo.toggleRightX(), value -> passageDeny = value);
        y += 22;
        var visibility = rule(panel, "visibility", current.visibility(), y, pad, labelW, ctrlX, lo.toggleRightX(), value -> visibilityDeny = value);
        y += 24;

        label(panel, "funding", pad, y + 3, labelW);
        var fundingLabel = new TextWidget(fundingName());
        fundingLabel.setTextSize(SkillGuiTokens.FONT_BODY);
        fundingLabel.setGravity(Gravity.CENTER_LEFT);
        fundingLabel.setLayoutParams(at(ctrlX + 4, y + 2, Math.max(24, ctrlW - 8), 14));
        var fundingButton = DarkmatterShapingScreen.textButton("", ctrlW, 18);
        fundingButton.setLayoutParams(at(ctrlX, y, ctrlW, 18));
        fundingButton.setTooltipText(Component.translatable(KEY + "funding_hint").getString());
        fundingButton.setOnClickListener(_ -> {
            var values = DarkmatterBlockBehavior.Funding.values();
            funding = values[(funding.ordinal() + 1) % values.length];
            fundingLabel.setText(fundingName());
        });
        panel.addChild("funding_button", fundingButton);
        panel.addChild("funding_label", fundingLabel);
        y += 22;

        if (lo.twoColumns()) {
            label(panel, "glint", col1X, y + 1, Math.max(24, colW - TOGGLE_WIDTH - 4));
            toggle(panel, "glint", lo.glintToggleX(), y, glint, checked -> glint = checked);
            label(panel, "jade_disguise", col2X, y + 1, Math.max(24, colW - TOGGLE_WIDTH - 4));
            toggle(panel, "jade_disguise", lo.jadeToggleX(), y, jadeDisguise, checked -> jadeDisguise = checked);
            y += 20;
        } else {
            label(panel, "glint", pad, y + 1, Math.max(24, lo.toggleRightX() - pad - 4));
            toggle(panel, "glint", lo.glintToggleX(), y, glint, checked -> glint = checked);
            y += 16;
            label(panel, "jade_disguise", pad, y + 1, Math.max(24, lo.toggleRightX() - pad - 4));
            toggle(panel, "jade_disguise", lo.jadeToggleX(), y, jadeDisguise, checked -> jadeDisguise = checked);
            y += 20;
        }

        int finalContentH = Math.max(formHeight, y + 6);
        panel.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(scrollWidth, finalContentH));
        scroll.setContent(panel);

        if (finalContentH > formHeight) {
            var scrollbar = new ScrollBarWidget(scroll, Orientation.VERTICAL);
            scrollbar.setShowBackground(true);
            scrollbar.setTrackColor(SkillGuiTokens.SCROLL_TRACK);
            scrollbar.setThumbColor(SkillGuiTokens.SCROLL_THUMB);
            scrollbar.setLayoutParams(at(frameWidth - 6, 4, 4, formHeight - 4));
            frame.addChild("scrollbar", scrollbar);
        }

        int doneW = Math.min(80, Math.max(52, frameWidth / 3));
        var status = new TextWidget("");
        status.setTextSize(SkillGuiTokens.FONT_MIN_READABLE);
        status.setLayoutParams(at(pad, formHeight + 13, Math.max(24, frameWidth - doneW - pad * 2 - 8), 16));
        frame.addChild("status", status);
        separator(frame, formHeight + 5, frameWidth, pad);
        var button = DarkmatterShapingScreen.textButton(Component.translatable("gui.done").getString(), doneW, 18, true);
        button.setLayoutParams(at(frameWidth - pad - doneW, formHeight + 11, doneW, 18));
        var form = new Form(template, packageName, range, delay, passage, visibility, status);
        button.setOnClickListener(_ -> save(form));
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

    private record Form(TextInputWidget template, TextInputWidget packageName, TextInputWidget range,
                        TextInputWidget delay, TextInputWidget passage, TextInputWidget visibility, TextWidget status) {}

    private void save(Form form) {
        try {
            var rawTemplate = form.template().getText().strip();
            var templateId = rawTemplate.isEmpty() ? null : Identifier.tryParse(rawTemplate);
            if (!rawTemplate.isEmpty() && (templateId == null || BuiltInRegistries.BLOCK.getOptional(templateId)
                    .filter(block -> !(block instanceof DarkmatterConfigurableBlock) && !block.defaultBlockState().isAir()).isEmpty())) {
                form.status().setText(Component.translatable(KEY + "invalid_template").getString());
                return;
            }
            var name = form.packageName().getText().strip();
            if (realShaping) {
                if (templateId == null) {
                    form.status().setText(Component.translatable(KEY + "invalid_template").getString());
                    return;
                }
                apply.accept(new DarkmatterBlockBehavior(Optional.of(templateId), 1, Optional.empty(), 0, 20,
                        DarkmatterBlockBehavior.Effect.NONE, DarkmatterBlockBehavior.AccessRule.NONE,
                        DarkmatterBlockBehavior.AccessRule.ALL, DarkmatterBlockBehavior.Funding.CASTER, glint, jadeDisguise, true), false);
                onClose();
                return;
            }
            apply.accept(new DarkmatterBlockBehavior(Optional.ofNullable(templateId),
                    Integer.parseInt(form.range().getText().strip()), name.isEmpty() ? Optional.empty() : Optional.of(name),
                    triggers, Integer.parseInt(form.delay().getText().strip()), effect,
                    parseRule(form.passage().getText(), passageDeny), parseRule(form.visibility().getText(), visibilityDeny), funding,
                    glint, jadeDisguise),
                    gravity);
            onClose();
        } catch (IllegalArgumentException invalid) {
            form.status().setText(Component.translatable(KEY + "invalid_settings").getString());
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
                                        int y, int pad, int labelW, int inputX, int toggleX, Consumer<Boolean> changed) {
        label(panel, key, pad, y + 3, labelW);
        var ids = rule.members().stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(","));
        int inputW = Math.max(36, toggleX - inputX - 4);
        var input = field(panel, key + "_input", ids, inputX, y, inputW, DarkmatterBlockBehavior.AccessRule.MAX_MEMBERS * 37);
        hint(input, key, "UUID");
        toggle(panel, key, toggleX, y + 3, rule.denyList(), changed)
                .setTooltipText(Component.translatable(KEY + "deny_list").getString());
        return input;
    }

    private static ToggleButtonWidget toggle(FrameLayoutWidget panel, String key, int x, int y,
                                             boolean checked, Consumer<Boolean> changed) {
        var toggle = new ToggleButtonWidget();
        toggle.updateChecked(checked);
        toggle.updateTrackColors(SkillGuiTokens.TOGGLE_TRACK_OFF, SkillGuiTokens.TOGGLE_TRACK_ON);
        toggle.updateThumbColors(SkillGuiTokens.TOGGLE_THUMB_OFF, SkillGuiTokens.TOGGLE_THUMB_ON);
        toggle.setLayoutParams(at(x, y, TOGGLE_WIDTH, 10));
        toggle.updateOnCheckedChangeListener((_, value) -> changed.accept(value));
        panel.addChild(key + "_toggle", toggle);
        return toggle;
    }

    private static void hint(TextInputWidget field, String key, String placeholder) {
        field.setHint(placeholder);
        field.setTooltipText(Component.translatable(KEY + key + "_hint").getString());
    }

    private static void separator(FrameLayoutWidget panel, int y, int containerWidth, int pad) {
        var rule = new FillWidget(y == 24 ? SkillGuiTokens.DIVIDER_STRONG : SkillGuiTokens.DIVIDER_INNER);
        rule.setLayoutParams(at(pad, y, Math.max(16, containerWidth - pad * 2), 1));
        panel.addChild("rule_" + y, rule);
    }

    private static TextInputWidget field(FrameLayoutWidget panel, String key, String value,
                                         int x, int y, int width, int length) {
        var field = new TextInputWidget(length);
        field.setText(value);
        field.setTextSize(SkillGuiTokens.FONT_BODY);
        field.setGravity(Gravity.CENTER_LEFT);
        field.setClearWhenEnter(false);
        field.setBackground(SkillGuiTokens.inputDrawable());
        field.setLayoutParams(at(x, y, width, 16).paddingLeft(4));
        panel.addChild(key, field);
        return field;
    }

    private static void label(FrameLayoutWidget panel, String key, int x, int y, int width) {
        var label = new TextWidget(Component.translatable(KEY + key).getString());
        label.setTextSize(key.equals("title") ? SkillGuiTokens.FONT_TITLE : SkillGuiTokens.FONT_CAPTION);
        label.setGravity(Gravity.CENTER_LEFT);
        label.setLayoutParams(at(x, y, width, 12));
        panel.addChild(key, label);
    }

    private static WidgetContainer.LayoutParams at(int x, int y, int width, int height) {
        return new FrameLayoutWidget.LayoutParams().size(width, height).gravity(Gravity.TOP_LEFT).margin(x, y, 0, 0);
    }
}
