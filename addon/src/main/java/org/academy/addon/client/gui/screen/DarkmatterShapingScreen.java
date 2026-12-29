package org.academy.addon.client.gui.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.academy.addon.client.AddonResources;
import org.academy.addon.client.darkmatter.DarkmatterClientState;
import org.academy.addon.common.darkmatter.*;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.addon.registry.AddonSkills;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.gui.chrome.SkillGuiTokens;
import org.academy.api.client.gui.chrome.SkillPanelScaffold;
import org.academy.api.client.gui.chrome.TerminalFrameWidget;
import org.academy.api.client.gui.layout.Gravity;
import org.academy.api.client.gui.layout.Orientation;
import org.academy.api.client.gui.layout.SizeMode;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.widget.*;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;

import static org.academy.AcademyServices.ABILITIES;

public final class DarkmatterShapingScreen extends UiScreen {
    private static final int MODIFIER_TOOLTIP_MAX_WIDTH = 180;
    private static final int MODIFIER_TOOLTIP_SCREEN_MARGIN = 24;
    private static final int ACCENT = AddonResources.ACCENT_DARKMATTER;
    record LayoutMetrics(
            int panelW,
            int panelH,
            int pad,
            int leftColW,
            int leftSepX,
            int midColX,
            int midColW,
            int rightSepX,
            int rightColX,
            int rightColW,
            int bodyTop,
            int listTop,
            int bodyBottom,
            int footerTop,
            int listHeight,
            int shapeBtnW,
            int modRowW,
            int paramsY,
            int paramsHeight,
            int blockHardnessY,
            int blockResistanceY,
            int blockCostY,
            int liquidCostY,
            int liquidParamsY,
            int liquidParamsHeight
    ) {
        int batchX() {
            return panelW - pad - DarkmatterBatchSelector.WIDTH;
        }
    }

    static LayoutMetrics computeLayout(int screenW, int screenH) {
        var bounds = SkillPanelScaffold.standardPanelBounds(screenW, screenH, 444, 232, 244, 168);
        int panelW = bounds.getWidth();
        int panelH = bounds.getHeight();
        int pad = panelW < 300 ? 6 : 10;
        int sepGap = panelW < 300 ? 7 : 14;
        int usableW = Math.max(96, panelW - pad * 2 - sepGap * 2);
        int minLeft = Math.clamp(usableW / 4, 36, 54);
        int preferredLeftWidth = usableW * 23 / 100;
        int leftColW = Math.clamp(preferredLeftWidth, minLeft, Math.min(96, usableW - 60));
        int remW = Math.max(40, usableW - leftColW);
        int midColW = Math.max(20, remW * 51 / 100);
        int rightColW = Math.max(20, remW - midColW);
        int leftSepX = pad + leftColW + sepGap / 2;
        int midColX = pad + leftColW + sepGap;
        int rightSepX = midColX + midColW + sepGap / 2;
        int rightColX = midColX + midColW + sepGap;

        int footerTop = Math.max(90, panelH - 28);
        int bodyTop = 29;
        int listTop = 41;
        int bodyBottom = Math.max(listTop + 24, footerTop - 3);
        int listHeight = Math.max(24, bodyBottom - listTop);
        int shapeBtnW = Math.max(24, leftColW - 6);
        int modRowW = Math.max(40, rightColW - 6);

        int paramsY = listTop + 61;
        int paramsHeight = Math.max(10, bodyBottom - paramsY);
        int blockHardnessY = listTop + 15;
        int blockResistanceY = listTop + 41;
        int blockCostY = Math.min(bodyBottom - 10, listTop + 67);
        int liquidCostY = listTop + 18;
        int liquidParamsY = listTop + 32;
        int liquidParamsHeight = Math.max(10, bodyBottom - liquidParamsY);
        return new LayoutMetrics(
                panelW, panelH, pad, leftColW, leftSepX, midColX, midColW,
                rightSepX, rightColX, rightColW, bodyTop, listTop, bodyBottom,
                footerTop, listHeight, shapeBtnW, modRowW, paramsY, paramsHeight,
                blockHardnessY, blockResistanceY, blockCostY, liquidCostY,
                liquidParamsY, liquidParamsHeight
        );
    }

    private LayoutMetrics layout = computeLayout(444, 232);

    private final Map<String, Integer> modifiers = new LinkedHashMap<>();
    private final Map<DarkmatterShape, ButtonWidget> shapeButtons = new LinkedHashMap<>();
    private final List<Widget> phaseWidgets = new ArrayList<>();
    private final List<Widget> blockWidgets = new ArrayList<>();
    private final List<ButtonWidget> materialButtons = new ArrayList<>();
    private final Map<FrameLayoutWidget, DarkmatterModifierType> modifierRows =
            new LinkedHashMap<>();
    private final Map<FrameLayoutWidget, FillWidget> modifierRowFills =
            new LinkedHashMap<>();
    private DarkmatterShape selectedShape = DarkmatterShape.TOOL;
    private int alphaPercent = 50;
    private @Nullable LinearLayoutWidget modifierContent;
    private @Nullable ScrollPanelWidget modifierScroll;
    private double lastModifierMouseX = Double.NaN;
    private double lastModifierMouseY = Double.NaN;
    private @Nullable TextWidget alphaLabel;
    private @Nullable TextWidget phaseHeader;
    private @Nullable TextWidget betaLabel;
    private @Nullable TextWidget budgetLabel;
    private @Nullable TextWidget costLabel;
    private @Nullable TextWidget parametersLabel;
    private @Nullable TextWidget selectionLabel;
    private @Nullable TextWidget statusLabel;
    private @Nullable TextWidget blockTemplateLabel;
    private @Nullable TextWidget blockEffectLabel;
    private @Nullable TextInputWidget hardnessInput;
    private @Nullable TextInputWidget resistanceInput;
    private @Nullable DarkmatterBatchSelector batchSelector;
    private @Nullable ButtonWidget createButton;
    private float blockHardness = DarkmatterBlockProfile.DEFAULT.hardness();
    private float blockResistance = DarkmatterBlockProfile.DEFAULT.explosionResistance();
    private boolean blockGravity = DarkmatterBlockProfile.DEFAULT.gravity();
    private DarkmatterBlockBehavior blockBehavior = DarkmatterBlockBehavior.NONE;
    private @Nullable DarkmatterLiquid blockLiquid;
    private boolean requestPending;

    public DarkmatterShapingScreen() {
        super(Component.translatable("screen.academy.darkmatter_shaping.title"));
        DarkmatterModifiers.bootstrap();
    }

    @Override
    protected void onInit() {
        shapeButtons.clear();
        phaseWidgets.clear();
        blockWidgets.clear();
        materialButtons.clear();
        modifierRows.clear();
        modifierRowFills.clear();
        layout = computeLayout(width, height);
        int panelW = layout.panelW();
        int panelH = layout.panelH();
        int pad = layout.pad();

        var panel = new FrameLayoutWidget();
        panel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(panelW, panelH).gravity(Gravity.CENTER));
        var frame = new TerminalFrameWidget();
        frame.setLayoutParams(new FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT));
        panel.addChild("background", frame);

        var accentTick = new FillWidget(ACCENT);
        accentTick.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(2, 10).gravity(Gravity.TOP_LEFT).margin(pad, 7, 0, 0));
        panel.addChild("title_accent", accentTick);
        panel.addChild("header_rule", rule(panelW - pad * 2, SkillGuiTokens.DIVIDER_STRONG,
                pad, 25));
        panel.addChild("footer_rule", rule(panelW - pad * 2, SkillGuiTokens.DIVIDER_INNER,
                pad, layout.footerTop()));
        int sepH = Math.max(1, layout.bodyBottom() - layout.bodyTop());
        panel.addChild("left_separator", verticalRule(layout.leftSepX(), layout.bodyTop(), sepH));
        panel.addChild("right_separator", verticalRule(layout.rightSepX(), layout.bodyTop(), sepH));

        var title = label("screen.academy.darkmatter_shaping.title", SkillGuiTokens.FONT_TITLE);
        if (panelW < 300) title.setTextSize(SkillGuiTokens.FONT_BODY);
        title.setGravity(Gravity.CENTER_LEFT);
        title.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(Math.max(24, layout.batchX() - pad - 10), 14).gravity(Gravity.TOP_LEFT).margin(pad + 6, 5, 0, 0));
        panel.addChild("title", title);
        batchSelector = new DarkmatterBatchSelector(batchSelector == null ? "1" : batchSelector.text(), this::refreshSummary);
        batchSelector.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(DarkmatterBatchSelector.WIDTH, 16).gravity(Gravity.TOP_LEFT).margin(layout.batchX(), 4, 0, 0));
        panel.addChild("batches", batchSelector);
        getRoot().addChild("darkmatter_shaping", panel);

        buildShapeList(panel);
        buildPhaseEditor(panel);
        buildModifierList(panel);
        buildFooter(panel);
        refreshAll();
    }

    private void buildShapeList(FrameLayoutWidget panel) {
        int pad = layout.pad();
        int listTop = layout.listTop();
        int listHeight = layout.listHeight();
        var section = label("screen.academy.darkmatter_shaping.shapes", SkillGuiTokens.FONT_CAPTION);
        section.setTextColor(SkillGuiTokens.TEXT_SECONDARY);
        section.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(layout.leftColW(), 10).gravity(Gravity.TOP_LEFT).margin(pad, layout.bodyTop(), 0, 0));
        panel.addChild("shape_header", section);

        int btnW = layout.shapeBtnW();
        var scroll = new ScrollPanelWidget();
        scroll.setScrollSpeed(18.0f);
        scroll.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(btnW + 1, listHeight).gravity(Gravity.TOP_LEFT).margin(pad, listTop, 0, 0));
        var content = new LinearLayoutWidget();
        content.setOrientation(Orientation.VERTICAL);
        content.setSpacing(2.0f);
        content.setLayoutParams(new LinearLayoutWidget.LayoutParams()
                .width(btnW).heightMode(SizeMode.WRAP_CONTENT));
        var index = 0;
        for (var shape : DarkmatterShape.values()) {
            var unlocked = shape.isUnlockedAt(currentAbilityLevel());
            var name = Component.translatable(shape.translationKey()).getString();
            var button = textButton(unlocked ? name : Component.translatable(
                    "screen.academy.darkmatter_shaping.locked.entry", name,
                    shape.requiredAbilityLevel()).getString(), btnW, 18);
            button.setOnClickListener(_ -> selectShape(shape));
            button.setEnabled(unlocked);
            button.setAlpha(unlocked ? 1.0f : 0.34f);
            button.setTooltipText((unlocked
                    ? Component.translatable("screen.academy.darkmatter_shaping.shape.tooltip",
                    shape.baseMatterCost())
                    : Component.translatable("screen.academy.darkmatter_shaping.shape.tooltip.locked",
                    shape.baseMatterCost(), shape.requiredAbilityLevel())).getString());
            shapeButtons.put(shape, button);
            content.addChild("shape_" + index++, button);
        }
        scroll.setContent(content);
        panel.addChild("shape_scroll", scroll);
        var bar = new ScrollBarWidget(scroll, Orientation.VERTICAL);
        bar.setShowBackground(true);
        bar.setTrackColor(SkillGuiTokens.SCROLL_TRACK);
        bar.setThumbColor(SkillGuiTokens.SCROLL_THUMB);
        bar.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(4, listHeight).gravity(Gravity.TOP_LEFT).margin(pad + btnW + 2, listTop, 0, 0));
        panel.addChild("shape_scrollbar", bar);
    }

    private void buildPhaseEditor(FrameLayoutWidget panel) {
        int midColX = layout.midColX();
        int midColW = layout.midColW();
        int listTop = layout.listTop();
        phaseHeader = label("screen.academy.darkmatter_shaping.phase", SkillGuiTokens.FONT_CAPTION);
        phaseHeader.setTextColor(SkillGuiTokens.TEXT_SECONDARY);
        phaseHeader.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(midColW, 10).gravity(Gravity.TOP_LEFT).margin(midColX, layout.bodyTop(), 0, 0));
        panel.addChild("phase_header", phaseHeader);

        selectionLabel = new TextWidget("");
        selectionLabel.setTextSize(SkillGuiTokens.FONT_HEADING);
        selectionLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(midColW, 11).gravity(Gravity.TOP_LEFT).margin(midColX, listTop, 0, 0));
        panel.addChild("selection", selectionLabel);

        int halfMid = Math.max(24, midColW / 2 - 1);
        alphaLabel = new TextWidget("");
        alphaLabel.setTextSize(SkillGuiTokens.FONT_CAPTION);
        alphaLabel.setGravity(Gravity.CENTER_LEFT);
        alphaLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(halfMid, 9).gravity(Gravity.TOP_LEFT).margin(midColX, listTop + 14, 0, 0));
        panel.addChild("alpha", alphaLabel);
        phaseWidgets.add(alphaLabel);
        betaLabel = new TextWidget("");
        betaLabel.setTextSize(SkillGuiTokens.FONT_CAPTION);
        betaLabel.setGravity(Gravity.CENTER_RIGHT);
        betaLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(halfMid, 9).gravity(Gravity.TOP_LEFT).margin(midColX + midColW - halfMid, listTop + 14, 0, 0));
        panel.addChild("beta", betaLabel);
        phaseWidgets.add(betaLabel);

        var slider = new SeekBarWidget();
        slider.setMin(0.0f);
        slider.setMax(100.0f);
        slider.setProgress(alphaPercent);
        slider.setKeyProgressIncrement(1);
        slider.setBarColors(SkillGuiTokens.SLIDER_TRACK, SkillGuiTokens.SLIDER_FILL);
        slider.setTooltipText(Component.translatable(
                "screen.academy.darkmatter_shaping.phase_hint").getString());
        slider.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(midColW, 7).gravity(Gravity.TOP_LEFT).margin(midColX, listTop + 26, 0, 0));
        slider.setOnSeekBarChangeListener(new SeekBarWidget.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBarWidget seekBar, float progress, boolean fromUser) {
                alphaPercent = Math.round(progress);
                refreshSummary();
            }

            @Override
            public void onStartTrackingTouch(SeekBarWidget seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBarWidget seekBar) {
            }
        });
        panel.addChild("phase_slider", slider);
        phaseWidgets.add(slider);

        budgetLabel = new TextWidget("");
        budgetLabel.setTextSize(SkillGuiTokens.FONT_CAPTION);
        budgetLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(midColW, 9).gravity(Gravity.TOP_LEFT).margin(midColX, listTop + 37, 0, 0));
        panel.addChild("budget", budgetLabel);
        phaseWidgets.add(budgetLabel);
        costLabel = new TextWidget("");
        costLabel.setTextSize(SkillGuiTokens.FONT_CAPTION);
        costLabel.setTextColor(SkillGuiTokens.TEXT_SECONDARY);
        costLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(midColW, 9).gravity(Gravity.TOP_LEFT).margin(midColX, listTop + 49, 0, 0));
        panel.addChild("cost", costLabel);

        parametersLabel = new TextWidget("");
        parametersLabel.setTextSize(SkillGuiTokens.FONT_MIN_READABLE);
        parametersLabel.setTextColor(SkillGuiTokens.TEXT_SECONDARY);
        parametersLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(midColW, layout.paramsHeight()).gravity(Gravity.TOP_LEFT).margin(midColX, layout.paramsY(), 0, 0));
        panel.addChild("parameters", parametersLabel);

        buildBlockEditor(panel);
    }

    private void buildBlockEditor(FrameLayoutWidget panel) {
        hardnessInput = blockNumber(panel, "hardness", layout.blockHardnessY(), DarkmatterBlockProfile.MIN_HARDNESS,
                DarkmatterBlockProfile.MAX_HARDNESS, blockHardness, 1, value -> blockHardness = value);
        resistanceInput = blockNumber(panel, "resistance", layout.blockResistanceY(), DarkmatterBlockProfile.MIN_EXPLOSION_RESISTANCE,
                DarkmatterBlockProfile.MAX_EXPLOSION_RESISTANCE, blockResistance, 10, value -> blockResistance = value);
    }

    private TextInputWidget blockNumber(FrameLayoutWidget panel, String key, int y, float minimum, float maximum,
                                        float initial, int step, Consumer<Float> apply) {
        int midColX = layout.midColX();
        int midColW = layout.midColW();
        var prefix = "screen.academy.darkmatter_shaping.block." + key;
        var tooltip = Component.translatable(prefix + "_hint", decimal(minimum), decimal(maximum)).getString();
        int preferredFieldWidth = midColW * 42 / 100;
        int fieldW = Math.clamp(preferredFieldWidth, 28, 46);
        var title = label(prefix + "_label", SkillGuiTokens.FONT_CAPTION);
        title.setGravity(Gravity.CENTER_LEFT);
        title.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(Math.max(16, midColW - fieldW - 3), 14).gravity(Gravity.TOP_LEFT).margin(midColX, y, 0, 0));
        var field = new TextInputWidget(12);
        field.setText(Float.toString(initial));
        field.setTextSize(SkillGuiTokens.FONT_BODY);
        field.setGravity(Gravity.CENTER_LEFT);
        field.setClearWhenEnter(false);
        field.setBackground(SkillGuiTokens.inputDrawable());
        field.setTooltipText(tooltip);
        field.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(fieldW, 14).gravity(Gravity.TOP_LEFT).margin(midColX + midColW - fieldW, y, 0, 0).paddingLeft(3));
        var slider = new SeekBarWidget();
        slider.setMin(minimum);
        slider.setMax(maximum);
        slider.setProgress(initial);
        slider.setKeyProgressIncrement(step);
        slider.setBarColors(SkillGuiTokens.SLIDER_TRACK, SkillGuiTokens.SLIDER_FILL);
        slider.setTooltipText(tooltip);
        slider.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(midColW, 6).gravity(Gravity.TOP_LEFT).margin(midColX, y + 16, 0, 0));
        slider.setOnSeekBarChangeListener(new SeekBarWidget.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBarWidget seekBar, float progress, boolean fromUser) {
                if (fromUser) field.setText(decimal(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBarWidget seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBarWidget seekBar) {
            }
        });
        field.setOnTextChanged(text -> {
            var value = parseBlockNumber(text, minimum, maximum);
            if (value != null) {
                apply.accept(value);
                slider.setProgress(value);
            }
            refreshSummary();
        });
        panel.addChild("block_" + key + "_label", title);
        panel.addChild("block_" + key + "_input", field);
        panel.addChild("block_" + key + "_slider", slider);
        blockWidgets.addAll(List.of(title, field, slider));
        return field;
    }

    static @Nullable Float parseBlockNumber(String text, float minimum, float maximum) {
        try {
            var value = Float.parseFloat(text.strip().replace(',', '.'));
            return Float.isFinite(value) && value >= minimum && value <= maximum ? value : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private boolean validBlockNumbers() {
        return selectedShape != DarkmatterShape.BLOCK || blockLiquid != null ||
                parseBlockNumber(Objects.requireNonNull(hardnessInput).getText(), DarkmatterBlockProfile.MIN_HARDNESS,
                        DarkmatterBlockProfile.MAX_HARDNESS) != null &&
                parseBlockNumber(Objects.requireNonNull(resistanceInput).getText(), DarkmatterBlockProfile.MIN_EXPLOSION_RESISTANCE,
                        DarkmatterBlockProfile.MAX_EXPLOSION_RESISTANCE) != null;
    }

    private void buildModifierList(FrameLayoutWidget panel) {
        int rightColX = layout.rightColX();
        int rightColW = layout.rightColW();
        int listTop = layout.listTop();
        int listHeight = layout.listHeight();
        var section = label("screen.academy.darkmatter_shaping.modifiers", SkillGuiTokens.FONT_CAPTION);
        section.setTextColor(SkillGuiTokens.TEXT_SECONDARY);
        section.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(rightColW, 10).gravity(Gravity.TOP_LEFT).margin(rightColX, layout.bodyTop(), 0, 0));
        panel.addChild("modifier_header", section);
        int matGap = rightColW < 92 ? 2 : 3;
        int matW = Math.max(16, (rightColW - matGap * 2) / 3);
        int matLastW = Math.max(16, rightColW - (matW + matGap) * 2);
        addBlockMaterial(panel, null, "solid", rightColX, listTop, matW);
        addBlockMaterial(panel, DarkmatterLiquid.WATER, "water", rightColX + matW + matGap, listTop, matW);
        addBlockMaterial(panel, DarkmatterLiquid.LAVA, "lava", rightColX + (matW + matGap) * 2, listTop, matLastW);
        int behaviorY = listTop + 22;
        var behaviorButton = textButton(Component.translatable(
                "screen.academy.darkmatter_shaping.block_behavior.edit").getString(), rightColW, 18);
        behaviorButton.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(rightColW, 18).gravity(Gravity.TOP_LEFT).margin(rightColX, behaviorY, 0, 0));
        behaviorButton.setTooltipText(Component.translatable(
                "screen.academy.darkmatter_shaping.block_behavior.open_hint").getString());
        behaviorButton.setOnClickListener(_ -> Minecraft.getInstance().gui.setScreen(
                new DarkmatterBlockBehaviorScreen(this, blockBehavior, blockGravity, (value, gravity) -> {
                    blockBehavior = value;
                    blockGravity = gravity;
                })));
        panel.addChild("block_behavior", behaviorButton);
        blockWidgets.add(behaviorButton);
        int summaryTop = behaviorY + 22;
        int summaryAvail = Math.max(20, layout.bodyBottom() - summaryTop);
        int summaryH = Math.clamp((summaryAvail - 2) / 2, 10, 18);
        blockTemplateLabel = blockSummary(panel, "template", summaryTop, summaryH);
        blockEffectLabel = blockSummary(panel, "effect", summaryTop + summaryH + 2,
                Math.clamp(layout.bodyBottom() - (summaryTop + summaryH + 2), 10, 18));
        int modRowW = layout.modRowW();
        modifierScroll = new ScrollPanelWidget();
        modifierScroll.setScrollSpeed(18.0f);
        modifierScroll.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(modRowW + 1, listHeight).gravity(Gravity.TOP_LEFT).margin(rightColX, listTop, 0, 0));
        modifierContent = new LinearLayoutWidget();
        modifierContent.setOrientation(Orientation.VERTICAL);
        modifierContent.setSpacing(2.0f);
        modifierContent.setLayoutParams(new LinearLayoutWidget.LayoutParams()
                .width(modRowW).heightMode(SizeMode.WRAP_CONTENT));
        modifierScroll.setContent(modifierContent);
        panel.addChild("modifier_scroll", modifierScroll);
        var modifierBar = new ScrollBarWidget(modifierScroll, Orientation.VERTICAL);
        modifierBar.setShowBackground(true);
        modifierBar.setTrackColor(SkillGuiTokens.SCROLL_TRACK);
        modifierBar.setThumbColor(SkillGuiTokens.SCROLL_THUMB);
        modifierBar.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(4, listHeight).gravity(Gravity.TOP_LEFT).margin(rightColX + modRowW + 2, listTop, 0, 0));
        panel.addChild("modifier_scrollbar", modifierBar);
        phaseWidgets.add(modifierScroll);
        phaseWidgets.add(modifierBar);
    }

    private void addBlockMaterial(FrameLayoutWidget panel, @Nullable DarkmatterLiquid liquid, String key, int x, int y, int w) {
        var button = textButton(Component.translatable("screen.academy.darkmatter_shaping.form." + key).getString(), w, 18);
        button.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(w, 18).gravity(Gravity.TOP_LEFT).margin(x, y, 0, 0));
        button.setOnClickListener(_ -> {
            blockLiquid = liquid;
            refreshSummary();
        });
        panel.addChild("block_form_" + key, button);
        materialButtons.add(button);
    }

    private TextWidget blockSummary(FrameLayoutWidget panel, String key, int y, int height) {
        var text = new TextWidget("");
        text.setTextSize(SkillGuiTokens.FONT_CAPTION);
        text.setTextColor(SkillGuiTokens.TEXT_SECONDARY);
        text.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(layout.rightColW(), height).gravity(Gravity.TOP_LEFT).margin(layout.rightColX(), y, 0, 0));
        panel.addChild("block_summary_" + key, text);
        blockWidgets.add(text);
        return text;
    }

    private void buildFooter(FrameLayoutWidget panel) {
        int pad = layout.pad();
        int panelW = layout.panelW();
        int footerY = layout.footerTop() + 5;
        int createW = Math.clamp(layout.rightColW(), 68, 116);
        int statusW = Math.max(24, panelW - createW - pad * 2 - 8);
        statusLabel = new TextWidget("");
        statusLabel.setTextSize(SkillGuiTokens.FONT_CAPTION);
        statusLabel.setTextColor(SkillGuiTokens.TEXT_SECONDARY);
        statusLabel.setGravity(Gravity.CENTER_LEFT);
        statusLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(statusW, 16).gravity(Gravity.TOP_LEFT).margin(pad, footerY + 1, 0, 0));
        panel.addChild("status", statusLabel);
        createButton = textButton(Component.translatable(
                "screen.academy.darkmatter_shaping.create").getString(), createW, 18, true);
        createButton.setOnClickListener(_ -> submit());
        createButton.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(createW, 18).gravity(Gravity.TOP_LEFT).margin(panelW - pad - createW, footerY, 0, 0));
        panel.addChild("create", createButton);
    }

    private void selectShape(DarkmatterShape shape) {
        if (!shape.isUnlockedAt(currentAbilityLevel())) {
            showLevelRequirement(shape.requiredAbilityLevel());
            return;
        }
        selectedShape = shape;
        modifiers.entrySet().removeIf(entry -> DarkmatterShapingRegistries
                .modifier(entry.getKey()).map(type -> !type.supports(shape)).orElse(true));
        refreshAll();
    }

    private void refreshAll() {
        shapeButtons.forEach((shape, button) -> {
            var unlocked = shape.isUnlockedAt(currentAbilityLevel());
            button.setSelected(unlocked && shape == selectedShape);
            button.setEnabled(unlocked);
            button.setAlpha(unlocked ? 1.0f : 0.34f);
        });
        rebuildModifierRows();
        refreshSummary();
    }

    private void rebuildModifierRows() {
        modifierRows.clear();
        modifierRowFills.clear();
        var modifierContent = Objects.requireNonNull(this.modifierContent);
        modifierContent.clearChildren();
        var index = 0;
        for (var type : DarkmatterShapingRegistries.modifiers()) {
            if (!type.supports(selectedShape)) continue;
            modifierContent.addChild("modifier_" + index++, modifierRow(type));
        }
        if (index == 0) {
            var empty = new TextWidget(Component.translatable(
                    "screen.academy.darkmatter_shaping.modifiers.none").getString());
            empty.setTextSize(SkillGuiTokens.FONT_CAPTION);
            empty.setTextColor(SkillGuiTokens.TEXT_MUTED);
            empty.setLayoutParams(new LinearLayoutWidget.LayoutParams().size(layout.modRowW(), 18));
            modifierContent.addChild("modifier_empty", empty);
        }
    }

    private FrameLayoutWidget modifierRow(DarkmatterModifierType type) {
        int modRowW = layout.modRowW();
        int stepW = modRowW < 84 ? 14 : 16;
        var row = new FrameLayoutWidget();
        row.setLayoutParams(new LinearLayoutWidget.LayoutParams().size(modRowW, 18));
        var fill = new FillWidget(SkillGuiTokens.SURFACE_ROW);
        fill.setLayoutParams(new FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT));
        row.addChild("fill", fill);
        var minus = textButton("−", stepW, 16);
        minus.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(stepW, 16).gravity(Gravity.CENTER_LEFT).marginLeft(1));
        minus.setOnClickListener(_ -> changeModifier(type, -1));
        row.addChild("minus", minus);
        int level = modifiers.getOrDefault(type.id(), 0);
        var name = Component.translatable(type.nameKey()).getString();
        var unlocked = type.isUnlockedAt(currentAbilityLevel());
        var displayName = unlocked ? name : Component.translatable(
                "screen.academy.darkmatter_shaping.locked.entry", name,
                type.requiredAbilityLevel()).getString();
        var text = new TextWidget(displayName + (level > 0 ? "  " + level : ""));
        text.setTextSize(SkillGuiTokens.FONT_CAPTION);
        text.setGravity(Gravity.CENTER);
        text.setAlpha(unlocked ? (level > 0 ? 1.0f : 0.72f) : 0.34f);
        text.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(Math.max(16, modRowW - stepW * 2 - 4), 16).gravity(Gravity.CENTER));
        row.addChild("name", text);
        var plus = textButton("+", stepW, 16);
        plus.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(stepW, 16).gravity(Gravity.CENTER_RIGHT).marginRight(1));
        plus.setOnClickListener(_ -> changeModifier(type, 1));
        minus.setEnabled(unlocked);
        plus.setEnabled(unlocked);
        minus.setAlpha(unlocked ? 1.0f : 0.34f);
        plus.setAlpha(unlocked ? 1.0f : 0.34f);
        row.addChild("plus", plus);
        modifierRows.put(row, type);
        modifierRowFills.put(row, fill);
        return row;
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor graphics,
            int mouseX,
            int mouseY,
            float partialTick
    ) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        extractModifierTooltip(graphics, mouseX, mouseY);
    }

    private void extractModifierTooltip(
            GuiGraphicsExtractor graphics,
            int mouseX,
            int mouseY
    ) {
        var type = modifierAt(mouseX, mouseY);
        if (type == null) return;
        var level = modifiers.getOrDefault(type.id(), 0);
        var maxWidth = modifierTooltipTextWidth(width);
        var lines = new ArrayList<Component>();
        addWrappedTooltipText(lines, Component.translatable(type.nameKey()).getString(),
                maxWidth, ACCENT & 0xFFFFFF);
        addWrappedTooltipText(lines, Component.translatable(
                        "screen.academy.darkmatter_shaping.modifier.detail.stats",
                        level, type.maxLevel(), type.pointCost()).getString(),
                maxWidth, 0xAEB7C5);
        addWrappedTooltipText(lines, Component.translatable(
                        "screen.academy.darkmatter_shaping.modifier.detail.effect").getString(),
                maxWidth, 0xD8DCE5);
        addWrappedTooltipText(lines, Component.translatable(type.descriptionKey()).getString(),
                maxWidth, 0xFFFFFF);
        if (!type.isUnlockedAt(currentAbilityLevel())) {
            addWrappedTooltipText(lines, Component.translatable(
                            "screen.academy.darkmatter_shaping.modifier.detail.locked",
                            type.requiredAbilityLevel()).getString(),
                    maxWidth, 0xFF966C);
        }
        graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
    }

    static int modifierTooltipTextWidth(int screenWidth) {
        return Math.clamp(
                screenWidth - MODIFIER_TOOLTIP_SCREEN_MARGIN, 1,
                MODIFIER_TOOLTIP_MAX_WIDTH);
    }

    private void addWrappedTooltipText(
            List<Component> lines,
            String text,
            int maxWidth,
            int color
    ) {
        for (var paragraph : text.split("\\R", -1)) {
            if (paragraph.isEmpty()) {
                lines.add(Component.empty());
                continue;
            }
            var start = 0;
            while (start < paragraph.length()) {
                var end = start;
                var lastBreak = -1;
                while (end < paragraph.length()) {
                    var next = paragraph.offsetByCodePoints(end, 1);
                    if (end > start && font.width(paragraph.substring(start, next)) > maxWidth) {
                        break;
                    }
                    end = next;
                    if (Character.isWhitespace(paragraph.codePointBefore(end))) {
                        lastBreak = end;
                    }
                }
                if (end < paragraph.length() && lastBreak > start) end = lastBreak;
                var line = paragraph.substring(start, end).strip();
                if (!line.isEmpty()) lines.add(Component.literal(line).withColor(color));
                start = end;
                while (start < paragraph.length()
                        && Character.isWhitespace(paragraph.codePointAt(start))) {
                    start = paragraph.offsetByCodePoints(start, 1);
                }
            }
        }
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        super.mouseMoved(mouseX, mouseY);
        lastModifierMouseX = mouseX;
        lastModifierMouseY = mouseY;
        updateModifierHover(mouseX, mouseY);
    }

    @Override
    public boolean mouseScrolled(
            double mouseX,
            double mouseY,
            double scrollX,
            double scrollY
    ) {
        var handled = super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        lastModifierMouseX = mouseX;
        lastModifierMouseY = mouseY;
        updateModifierHover(mouseX, mouseY);
        return handled;
    }

    @Override
    public void tick() {
        super.tick();
        if (Double.isFinite(lastModifierMouseX)
                && Double.isFinite(lastModifierMouseY)) {
            updateModifierHover(lastModifierMouseX, lastModifierMouseY);
        }
    }

    private void updateModifierHover(double mouseX, double mouseY) {
        var selected = modifierAt(mouseX, mouseY);
        var selectedRow = rowFor(selected);
        modifierRows.forEach((row, _) -> modifierRowFills.get(row).setColor(
                row == selectedRow ? 0x507680DE : 0x28000000));
    }

    private @Nullable DarkmatterModifierType modifierAt(double mouseX, double mouseY) {
        if (modifierScroll == null || !modifierScroll.isMouseOver(mouseX, mouseY)) return null;
        for (var entry : modifierRows.entrySet()) {
            if (entry.getKey().isMouseOver(mouseX, mouseY)) return entry.getValue();
        }
        return null;
    }

    private @Nullable FrameLayoutWidget rowFor(@Nullable DarkmatterModifierType type) {
        if (type == null) return null;
        for (var entry : modifierRows.entrySet()) {
            if (entry.getValue() == type) return entry.getKey();
        }
        return null;
    }

    private void changeModifier(DarkmatterModifierType type, int delta) {
        if (!type.isUnlockedAt(currentAbilityLevel())) {
            showLevelRequirement(type.requiredAbilityLevel());
            return;
        }
        var current = modifiers.getOrDefault(type.id(), 0);
        var next = Math.clamp(current + delta, 0, type.maxLevel());
        if (next > 0) {
            for (var conflict : type.conflicts()) modifiers.remove(conflict);
            var candidate = new LinkedHashMap<>(modifiers);
            candidate.put(type.id(), next);
            if (!clientValidation(candidate).valid()) return;
            modifiers.put(type.id(), next);
        } else {
            modifiers.remove(type.id());
        }
        rebuildModifierRows();
        refreshSummary();
    }

    private DarkmatterShaping.Server.ModifierValidation clientValidation(
            Map<String, Integer> candidate) {
        return DarkmatterShaping.Server.validateModifiers(selectedShape, candidate, currentAbilityLevel(), milestone());
    }

    private static int milestone() {
        return ABILITIES.clientPolicy().enabled()
                ? AbilitySystemClient.getSkillProficiencyMilestone(AddonSkills.DARKMATTER_SHAPING.get()) : 0;
    }

    private void refreshSummary() {
        var validation = clientValidation(modifiers);
        var blockMode = selectedShape == DarkmatterShape.BLOCK;
        var liquidMode = blockMode && blockLiquid != null;
        Objects.requireNonNull(phaseHeader).setText(Component.translatable("screen.academy.darkmatter_shaping."
                + (liquidMode ? "form.liquid" : blockMode ? "block.physical" : "phase")).getString());
        setGroupVisible(phaseWidgets, !blockMode);
        setGroupVisible(blockWidgets, blockMode && !liquidMode);
        for (int i = 0; i < materialButtons.size(); i++) {
            var button = materialButtons.get(i);
            button.setVisibility(blockMode ? Widget.Visibility.VISIBLE : Widget.Visibility.GONE);
            button.setEnabled(blockMode && !requestPending);
            button.setSelected(i == (blockLiquid == null ? 0 : blockLiquid == DarkmatterLiquid.WATER ? 1 : 2));
        }
        var parametersLabel = Objects.requireNonNull(this.parametersLabel);
        parametersLabel.setVisibility(blockMode && !liquidMode ? Widget.Visibility.GONE : Widget.Visibility.VISIBLE);
        var costLabel = Objects.requireNonNull(this.costLabel);
        costLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(layout.midColW(), 9).gravity(Gravity.TOP_LEFT)
                .margin(layout.midColX(), liquidMode ? layout.liquidCostY() : blockMode ? layout.blockCostY() : layout.listTop() + 49, 0, 0));
        parametersLabel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(layout.midColW(), liquidMode ? layout.liquidParamsHeight() : layout.paramsHeight())
                .gravity(Gravity.TOP_LEFT)
                .margin(layout.midColX(), liquidMode ? layout.liquidParamsY() : layout.paramsY(), 0, 0));
        Objects.requireNonNull(selectionLabel).setText(Component.translatable(selectedShape.translationKey()).getString());
        Objects.requireNonNull(alphaLabel).setText(Component.translatable(
                "screen.academy.darkmatter_shaping.alpha", alphaPercent).getString());
        Objects.requireNonNull(betaLabel).setText(Component.translatable(
                "screen.academy.darkmatter_shaping.beta", 100 - alphaPercent).getString());
        Objects.requireNonNull(budgetLabel).setText(Component.translatable(
                "screen.academy.darkmatter_shaping.budget",
                validation.usedPoints(), validation.budget()).getString());
        var batchSelector = Objects.requireNonNull(this.batchSelector);
        batchSelector.refresh(requestPending);
        int batches = batchSelector.batches();
        var validBatches = batchSelector.valid();
        var cost = validBatches ? DarkmatterShaping.Server.batchCost(
                liquidMode ? blockLiquid.baseMatterCost() : selectedShape.baseMatterCost(),
                liquidMode ? 0 : validation.usedPoints(), milestone(), batches) : 0;
        costLabel.setText(validBatches ? Component.translatable(
                "screen.academy.darkmatter_shaping.cost", formatCost(cost)).getString() : "");
        var key = "screen.academy.darkmatter_shaping.block_behavior.";
        var template = blockBehavior.template()
                .flatMap(BuiltInRegistries.BLOCK::getOptional)
                .map(block -> block.getName().getString())
                .orElseGet(() -> Component.translatable(key + "default_template").getString());
        updateBlockSummary(Objects.requireNonNull(blockTemplateLabel), Component.translatable(key + "template_summary", template));
        updateBlockSummary(Objects.requireNonNull(blockEffectLabel), Component.translatable(key + "effect_summary",
                Component.translatable(key + "effect." + blockBehavior.effect().id())));
        parametersLabel.setText(!liquidMode ? parameterText(previewProfile()) : validBatches ? Component.translatable(
                "screen.academy.darkmatter_shaping.form.requires_bucket", batches).getString() : "");
        var canCreate = !requestPending && validBatches && validation.valid() && validBlockNumbers();
        if (createButton != null) {
            createButton.setEnabled(canCreate);
            createButton.setAlpha(canCreate ? 1.0f : 0.34f);
        }
        if (!requestPending) {
            var requiredLevel = firstLockedRequirement();
            if (requiredLevel > 0) showLevelRequirement(requiredLevel);
            else if (!validBatches) statusLabel().setText(Component.translatable(
                    DarkmatterShaping.Result.INVALID_BATCHES.translationKey()).getString());
            else if (!validBlockNumbers()) statusLabel().setText(Component.translatable(
                    "screen.academy.darkmatter_shaping.block.invalid_number").getString());
            else if (!validation.valid()) statusLabel().setText(Component.translatable(
                    DarkmatterShaping.Result.INVALID_PROFILE.translationKey()).getString());
            else statusLabel().setText(Component.translatable(
                    "screen.academy.darkmatter_shaping.output", liquidMode ? new ItemStack(blockLiquid.bucket()).getHoverName()
                            : Component.translatable(selectedShape.translationKey()),
                    selectedShape.isArmor() ? batches : batches * selectedShape.outputCount()).getString());
        }
    }

    static String formatCost(float cost) {
        var value = String.format(Locale.ROOT, "%.2f", cost);
        return value.endsWith(".00") ? value.substring(0, value.length() - 3)
                : value.endsWith("0") ? value.substring(0, value.length() - 1) : value;
    }

    private void updateBlockSummary(TextWidget label, Component component) {
        var message = component.getString();
        int maxW = Math.max(24, layout.rightColW() - 2);
        label.setText(font.width(message) <= maxW ? message : font.plainSubstrByWidth(message, Math.max(8, maxW - font.width("…"))) + "…");
        label.setTooltipText(message);
    }

    private DarkmatterShapingProfile previewProfile() {
        var level = Math.clamp(DarkmatterClientState.level(), 1, 5);
        var total = level * 50;
        var alpha = Math.round(total * alphaPercent / 100.0f);
        return new DarkmatterShapingProfile(level, alpha, total - alpha, modifiers);
    }

    private String parameterText(DarkmatterShapingProfile profile) {
        var alpha = profile.alphaPower();
        var beta = profile.betaPower();
        var penetration = DarkmatterShaping.Server.penetration(selectedShape, beta) * 100.0f;
        return switch (selectedShape) {
            case TOOL -> Component.translatable(
                    "screen.academy.darkmatter_shaping.parameters.tool",
                    DarkmatterShaping.Server.toolEfficiency(alpha),
                    DarkmatterShaping.Server.toolFortune(beta),
                    decimal(DarkmatterShaping.Server.directDamage(selectedShape, alpha)),
                    decimal(penetration)).getString();
            case SPEAR -> Component.translatable(
                    "screen.academy.darkmatter_shaping.parameters.spear",
                    decimal(DarkmatterShaping.Server.spearDamage(alpha)),
                    decimal(DarkmatterShaping.Server.spearRange(alpha)),
                    decimal(DarkmatterShaping.Server.spearSpeed(beta)),
                    decimal(penetration)).getString();
            case SWORD, TRIDENT -> Component.translatable(
                    "screen.academy.darkmatter_shaping.parameters.weapon",
                    decimal(DarkmatterShaping.Server.directDamage(selectedShape, alpha)),
                    decimal(penetration)).getString();
            case MACE -> Component.translatable(
                    "screen.academy.darkmatter_shaping.parameters.mace",
                    decimal(DarkmatterShaping.Server.phaseDamageBonus(alpha)),
                    decimal(penetration)).getString();
            case BOW, CROSSBOW, ARROW -> Component.translatable(
                    "screen.academy.darkmatter_shaping.parameters.ranged",
                    decimal(DarkmatterShaping.Server.phaseDamageBonus(alpha)),
                    decimal(penetration),
                    selectedShape == DarkmatterShape.CROSSBOW ? 8 : 15).getString();
            case ARMOR -> Component.translatable(
                    "screen.academy.darkmatter_shaping.parameters.armor",
                    decimal(DarkmatterShaping.Server.armorReduction(alpha) * 100.0f),
                    DarkmatterShaping.Server.armorWeaknessTicks(beta)).getString();
            case COATING -> Component.translatable(
                    "screen.academy.darkmatter_shaping.parameters.coating",
                    decimal(DarkmatterShaping.Server.phaseDamageBonus(alpha)),
                    DarkmatterShaping.Server.toolEfficiency(alpha),
                    DarkmatterShaping.Server.toolFortune(beta),
                    decimal(DarkmatterShaping.Server.penetration(
                            DarkmatterShape.TOOL, beta) * 100.0f)).getString();
            case BLOCK -> "";
        };
    }

    private DarkmatterBlockProfile blockProfile() {
        return new DarkmatterBlockProfile(blockHardness, blockResistance, blockGravity, blockBehavior);
    }

    private static void setGroupVisible(List<Widget> widgets, boolean visible) {
        for (var widget : widgets) {
            widget.setVisibility(visible ? Widget.Visibility.VISIBLE : Widget.Visibility.GONE);
            widget.setEnabled(visible);
        }
    }

    private static String decimal(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private void submit() {
        if (requestPending) return;
        var validation = clientValidation(modifiers);
        if (!validation.valid() || !validBlockNumbers()) return;
        var batchSelector = Objects.requireNonNull(this.batchSelector);
        if (!batchSelector.valid()) return;
        requestPending = true;
        batchSelector.refresh(true);
        statusLabel().setText(Component.translatable(
                "screen.academy.darkmatter_shaping.status.waiting").getString());
        if (createButton != null) {
            createButton.setEnabled(false);
            createButton.setAlpha(0.34f);
        }
        if (selectedShape == DarkmatterShape.BLOCK && blockLiquid != null) {
            DarkmatterShaping.Client.fillBucket(blockLiquid, batchSelector.batches());
        } else {
            DarkmatterShaping.Client.shape(selectedShape, alphaPercent, modifiers, blockProfile(), batchSelector.batches());
        }
    }

    private int firstLockedRequirement() {
        if (!selectedShape.isUnlockedAt(currentAbilityLevel())) {
            return selectedShape.requiredAbilityLevel();
        }
        for (var entry : modifiers.entrySet()) {
            if (entry.getValue() <= 0) continue;
            var type = DarkmatterShapingRegistries.modifier(entry.getKey()).orElse(null);
            if (type != null && !type.isUnlockedAt(currentAbilityLevel())) {
                return type.requiredAbilityLevel();
            }
        }
        return 0;
    }

    private TextWidget statusLabel() {
        return Objects.requireNonNull(statusLabel);
    }

    private void showLevelRequirement(int requiredLevel) {
        if (statusLabel != null) statusLabel.setText(Component.translatable(
                "screen.academy.darkmatter_shaping.locked.level", requiredLevel).getString());
    }

    private static int currentAbilityLevel() {
        return Math.clamp(DarkmatterClientState.level(), 1, 5);
    }

    public void acceptServerResult(DarkmatterShaping.Result result) {
        requestPending = false;
        if (result == DarkmatterShaping.Result.SHAPED) {
            if (Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.sendOverlayMessage(
                        Component.translatable(result.translationKey()));
            }
            Minecraft.getInstance().gui.setScreen(null);
            return;
        }
        refreshSummary();
        statusLabel().setText(Component.translatable(result.translationKey()).getString());
    }

    private static TextWidget label(String key, float size) {
        var label = new TextWidget(Component.translatable(key).getString());
        label.setTextSize(size);
        return label;
    }

    private static FillWidget rule(int width, int color, int x, int y) {
        var widget = new FillWidget(color);
        widget.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(width, 1).gravity(Gravity.TOP_LEFT).margin(x, y, 0, 0));
        return widget;
    }

    private static FillWidget verticalRule(int x, int y, int height) {
        var widget = new FillWidget(SkillGuiTokens.DIVIDER_INNER);
        widget.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(1, height).gravity(Gravity.TOP_LEFT).margin(x, y, 0, 0));
        return widget;
    }

    static ButtonWidget textButton(String text, int width, int height) {
        return textButton(text, width, height, false);
    }

    static ButtonWidget textButton(String text, int width, int height, boolean primary) {
        var button = new ButtonWidget();
        button.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(width, height));
        button.setBackground(SkillGuiTokens.planeDrawable(false, primary, false));
        var label = new TextWidget(text);
        label.setTextSize(SkillGuiTokens.FONT_BODY);
        label.setGravity(Gravity.CENTER);
        label.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .sizeMode(SizeMode.MATCH_PARENT).gravity(Gravity.CENTER));
        button.addChild("label", label);
        return button;
    }
}
