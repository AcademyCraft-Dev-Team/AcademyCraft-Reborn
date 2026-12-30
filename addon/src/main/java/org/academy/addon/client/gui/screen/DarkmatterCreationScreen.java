package org.academy.addon.client.gui.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.academy.addon.client.AddonResources;
import org.academy.addon.common.darkmatter.DarkmatterCreatureModuleType;
import org.academy.addon.common.darkmatter.DarkmatterCreatureRegistries;
import org.academy.addon.common.darkmatter.creature.DarkmatterCreatureBlueprint;
import org.academy.addon.common.darkmatter.skills.lv4.DarkmatterCreation;
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle;
import org.academy.addon.registry.AddonEntityTypes;
import org.academy.api.client.gui.chrome.SkillGuiTokens;
import org.academy.api.client.gui.chrome.SkillPanelScaffold;
import org.academy.api.client.gui.chrome.TerminalFrameWidget;
import org.academy.api.client.gui.layout.Gravity;
import org.academy.api.client.gui.layout.SizeMode;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.widget.*;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public final class DarkmatterCreationScreen extends UiScreen {
    private static final int PANEL_W = (int) AddonResources.ui.darkmatter_creation.panel_width;
    private static final int PANEL_H = 310;
    private static final int ACCENT = 0xFF8E99F3;
    private static final String[] HEADS = {
            DarkmatterCreatureRegistries.HEAD_JAW.toString(),
            DarkmatterCreatureRegistries.HEAD_CANNON.toString(),
            DarkmatterCreatureRegistries.HEAD_HOMING.toString()};
    private static final String[] TORSOS = {
            DarkmatterCreatureRegistries.TORSO_WALK.toString(),
            DarkmatterCreatureRegistries.TORSO_FLY.toString(),
            DarkmatterCreatureRegistries.TORSO_SWIM.toString()};
    private static final String[] LIMBS = {
            DarkmatterCreatureRegistries.LIMBS_GUARD.toString(),
            DarkmatterCreatureRegistries.LIMBS_MINER.toString(),
            DarkmatterCreatureRegistries.LIMBS_CARRIER.toString()};
    private static final String[] ADDITIONAL = {
            DarkmatterCreatureRegistries.ADDITIONAL_NONE.toString(),
            DarkmatterCreatureRegistries.ADDITIONAL_CARAPACE.toString(),
            DarkmatterCreatureRegistries.ADDITIONAL_SENSOR.toString(),
            DarkmatterCreatureRegistries.ADDITIONAL_WEAPON.toString()};
    private static final String[] MODULES = {
            DarkmatterCreatureRegistries.MODULE_GUARD.toString(),
            DarkmatterCreatureRegistries.MODULE_FOCUS.toString(),
            DarkmatterCreatureRegistries.MODULE_PICKUP.toString(),
            DarkmatterCreatureRegistries.MODULE_EXCAVATION.toString(),
            DarkmatterCreatureRegistries.MODULE_SCOUT.toString(),
            DarkmatterCreatureRegistries.MODULE_SELF_REPAIR.toString(),
            DarkmatterCreatureRegistries.MODULE_FORMATION.toString()};

    private static DarkmatterCreation.@Nullable EditorSnapshotPacket latest;
    private DarkmatterCreation.EditorSnapshotPacket snapshot;
    private DarkmatterCreatureBlueprint editing;
    private int selectedSlot;
    private Tab tab = Tab.BLUEPRINT;
    private boolean dirty;
    private int rosterPage;
    private int widgetCounter;
    private @Nullable TextInputWidget nameBox;
    private @Nullable FrameLayoutWidget panel;
    private @Nullable DarkmatterBeetle previewEntity;
    private int panelWidth = PANEL_W;
    private int panelHeight = PANEL_H;
    private int panelX;
    private int panelY;
    private boolean compact;
    private @Nullable String summonStatus;
    private final List<ModuleHoverTarget> moduleHoverTargets = new ArrayList<>();

    public DarkmatterCreationScreen() {
        super(Component.translatable("screen.academy.darkmatter_creation.title"));
        var current = latest;
        if (current == null) {
            var defaults = new ArrayList<DarkmatterCreatureBlueprint>();
            for (var slot = 0; slot < 4; slot++) {
                defaults.add(DarkmatterCreatureBlueprint.defaultFor(slot, 4));
            }
            snapshot = new DarkmatterCreation.EditorSnapshotPacket(0, 4, 0, defaults, List.of());
        } else {
            snapshot = current;
        }
        selectedSlot = snapshot.selectedSlot;
        editing = blueprint(selectedSlot);
    }

    public static void acceptSnapshot(DarkmatterCreation.EditorSnapshotPacket packet) {
        latest = packet;
        Minecraft.getInstance().execute(() -> {
            if (Minecraft.getInstance().gui.screen() instanceof DarkmatterCreationScreen screen) {
                screen.applySnapshot(packet);
            }
        });
    }

    public static void acceptRosterDelta(DarkmatterCreation.RosterDeltaPacket packet) {
        Minecraft.getInstance().execute(() -> {
            var current = latest;
            if (current == null || packet.baseRevision != current.revision
                    || packet.revision <= packet.baseRevision) {
                MisakaNetworkClient.send(DarkmatterCreation.EditorRequestPacket.INSTANCE);
                return;
            }
            var next = new DarkmatterCreation.EditorSnapshotPacket(packet.revision,
                    current.abilityLevel, current.selectedSlot, current.blueprints, packet.roster);
            latest = next;
            if (Minecraft.getInstance().gui.screen() instanceof DarkmatterCreationScreen screen) {
                screen.applySnapshot(next);
            }
        });
    }

    public static void acceptSummonResult(DarkmatterCreation.SummonResultPacket packet) {
        Minecraft.getInstance().execute(() -> {
            var minecraft = Minecraft.getInstance();
            var message = Component.translatable(packet.result.translationKey());
            if (minecraft.player != null) minecraft.player.sendOverlayMessage(message);
            if (minecraft.gui.screen() instanceof DarkmatterCreationScreen screen) {
                screen.summonStatus = message.getString();
                if (packet.result == DarkmatterCreation.SummonResult.SUMMONED) {
                    screen.tab = Tab.SUMMONED;
                    screen.rosterPage = 0;
                }
                screen.rebuild();
            }
        });
    }

    private void applySnapshot(DarkmatterCreation.EditorSnapshotPacket packet) {
        snapshot = packet;
        if (!dirty) {
            selectedSlot = packet.selectedSlot;
            editing = blueprint(selectedSlot);
            rebuild();
        } else if (tab == Tab.SUMMONED) {
            rebuild();
        }
    }

    private void rebuild() {
        clearWidgets();
        init();
    }

    @Override
    protected void onInit() {
        widgetCounter = 0;
        moduleHoverTargets.clear();
        nameBox = null;
        var bounds = SkillPanelScaffold.standardPanelBounds(width, height, PANEL_W, PANEL_H, 296, 212);
        panelWidth = bounds.getWidth();
        panelHeight = bounds.getHeight();
        panelX = bounds.getX();
        panelY = bounds.getY();
        compact = panelWidth < 460 || panelHeight < 268;

        panel = new FrameLayoutWidget();
        panel.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(panelWidth, panelHeight).gravity(Gravity.CENTER));
        var frame = new TerminalFrameWidget();
        frame.setLayoutParams(new FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT));
        panel.addChild("background", frame);
        addRule(8, 7, 2, 10, ACCENT);
        addRule(SkillGuiTokens.INSET_STANDARD, 28, panelWidth - 2 * SkillGuiTokens.INSET_STANDARD,
                1, SkillGuiTokens.DIVIDER_STRONG);
        addRule(10, 56, panelWidth - 20, 1, SkillGuiTokens.DIVIDER_INNER);
        addRule(SkillGuiTokens.INSET_STANDARD, panelHeight - 33, panelWidth - 2 * SkillGuiTokens.INSET_STANDARD,
                1, SkillGuiTokens.DIVIDER_INNER);

        var title = label(Component.translatable("screen.academy.darkmatter_creation.title").getString(),
                14, 6);
        title.setTextSize(SkillGuiTokens.FONT_TITLE);
        title.setTextColor(SkillGuiTokens.TEXT_PRIMARY);
        getRoot().addChild("darkmatter_creation", panel);

        int slotW = panelWidth < 380 ? 22 : 32;
        int slotStep = slotW + SkillGuiTokens.GAP_STANDARD;
        int slotsStartX = panelWidth - 10 - slotStep * 4 + SkillGuiTokens.GAP_STANDARD;
        for (var slot = 0; slot < 4; slot++) {
            var value = slot;
            addButton(slotsStartX + slot * slotStep, 5, slotW, (int) AddonResources.ui.darkmatter_creation.slot_button_height,
                    Integer.toString(slot + 1), () -> selectSlot(value), slot == selectedSlot, false, false);
        }
        var tabs = Tab.values();
        var tabGap = (int) AddonResources.ui.darkmatter_creation.tab_gap;
        var tabWidth = (panelWidth - 20 - tabGap * (tabs.length - 1)) / tabs.length;
        for (var i = 0; i < tabs.length; i++) {
            var value = tabs[i];
            addButton(10 + i * (tabWidth + tabGap), 33, tabWidth, 18,
                    Component.translatable(value.key).getString(), () -> {
                        commitName();
                        tab = value;
                        rebuild();
                    }, tab == value, false, false);
        }

        switch (tab) {
            case BLUEPRINT -> buildBlueprintTab();
            case PARTS -> buildPartsTab();
            case PHASE -> buildPhaseTab();
            case MODULES -> buildModulesTab();
            case SUMMONED -> buildSummonedTab();
        }
        if (tab != Tab.SUMMONED) {
            int saveW = panelWidth < 360 ? 78 : (int) AddonResources.ui.darkmatter_creation.save_button_width;
            int summonW = panelWidth < 360 ? 86 : (int) AddonResources.ui.darkmatter_creation.summon_button_width;
            addButton(panelWidth - 10 - saveW - summonW - 6, panelHeight - 26, saveW, 19,
                    tr("screen.academy.darkmatter_creation.save"), this::save, false, false, false);
            addButton(panelWidth - 10 - summonW, panelHeight - 26, summonW, 19,
                    tr("screen.academy.darkmatter_creation.summon"), this::saveAndSummon, false, false, true);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                   float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        extractCreaturePreview(graphics, mouseX, mouseY);
        extractModuleTooltip(graphics, mouseX, mouseY);
    }

    private void extractCreaturePreview(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (compact || tab == Tab.MODULES || tab == Tab.SUMMONED
                || Minecraft.getInstance().level == null) return;
        if (previewEntity == null || previewEntity.level() != Minecraft.getInstance().level) {
            previewEntity = new DarkmatterBeetle(AddonEntityTypes.DARKMATTER_BEETLE.get(),
                    Minecraft.getInstance().level);
            previewEntity.setId(Integer.MIN_VALUE + 1);
        }
        previewEntity.applyBlueprint(editing, selectedSlot, snapshot.abilityLevel, 0, false);
        InventoryScreen.extractEntityInInventoryFollowsMouse(graphics,
                panelX + panelWidth - 184, panelY + 66,
                panelX + panelWidth - 18, panelY + panelHeight - 42,
                62, 0.0f, mouseX, mouseY, previewEntity);
    }

    private void extractModuleTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (tab != Tab.MODULES) return;
        for (var target : moduleHoverTargets) {
            if (mouseX < panelX + target.x || mouseX >= panelX + target.x + target.width
                    || mouseY < panelY + target.y || mouseY >= panelY + target.y + target.height) {
                continue;
            }
            graphics.setComponentTooltipForNextFrame(font, List.of(
                    Component.literal(moduleName(target.module)),
                    Component.literal(moduleDescription(target.module))
                            .withColor(AddonResources.ui.darkmatter_creation.tooltip_description)
            ), mouseX, mouseY);
            return;
        }
    }

    private void buildBlueprintTab() {
        int marginX = compact ? 14 : 26;
        int contentW = Math.max(120, compact ? panelWidth - marginX * 2 : 238);
        int bodyTop = 62;
        int bodyBottom = panelHeight - 36;
        int inputY = compact ? bodyTop + 4 : 82;
        nameBox = new TextInputWidget(32);
        nameBox.setText(editing.name());
        nameBox.setHint(tr("screen.academy.darkmatter_creation.name"));
        nameBox.setClearWhenEnter(false);
        nameBox.setWhenEnter(_ -> commitName());
        nameBox.setOnFocusLost(this::commitName);
        nameBox.setBackground(SkillGuiTokens.inputDrawable());
        nameBox.setTextSize(SkillGuiTokens.FONT_BODY);
        nameBox.setGravity(Gravity.CENTER_LEFT);
        nameBox.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(contentW, SkillGuiTokens.CONTROL_HEIGHT)
                .gravity(Gravity.TOP_LEFT).margin(marginX, inputY, 0, 0).paddingLeft(5));
        initializedPanel().addChild("name", nameBox);

        int investmentY = compact ? inputY + 24 : 124;
        int stepBtnW = compact ? Math.clamp(contentW / 4, 44, 60) : 76;
        int plusX = compact ? marginX + contentW - stepBtnW : 188;
        int invLabelX = marginX + stepBtnW + 6;
        addButton(marginX, investmentY, stepBtnW, SkillGuiTokens.CONTROL_HEIGHT,
                "− 5 MP", () -> changeInvestment(-5), false, false);
        addButton(plusX, investmentY, stepBtnW, SkillGuiTokens.CONTROL_HEIGHT,
                "+ 5 MP", () -> changeInvestment(5), false, false);
        addLabel("screen.academy.darkmatter_creation.investment", invLabelX, investmentY + 5,
                "  " + editing.investment() + " MP");
        var strength = editing.effectiveInvestment(0) / 5.0;
        int lineStep = compact ? Math.clamp((bodyBottom - (investmentY + 24)) / 3, 12, 18) : 21;
        int statsY = compact ? investmentY + 24 : 170;
        addLabelLiteral(fit(tr("screen.academy.darkmatter_creation.stats",
                        String.format("%.0f", 8 + 2 * strength),
                        String.format("%.1f", 2 + .4 * strength),
                        String.format("%.1f", Math.min(20, .5 * strength)),
                        String.format("%.3f", .20 + .004 * strength)), contentW),
                marginX, statsY);
        addLabelLiteral(fit(tr("screen.academy.darkmatter_creation.module_usage",
                        editing.moduleCost(), editing.moduleBudget()), contentW),
                marginX, statsY + lineStep);
        var errors = editing.validate(snapshot.abilityLevel);
        addLabelLiteral(fit(summonStatus != null ? summonStatus : errors.isEmpty()
                                ? tr("screen.academy.darkmatter_creation.valid")
                                : tr("screen.academy.darkmatter_creation.invalid",
                                String.join(", ", errors.stream().map(this::validationError).toList())),
                        compact ? contentW : 306),
                marginX, Math.min(bodyBottom - 12, statsY + lineStep * 2));
    }

    private void buildPartsTab() {
        int startX = compact ? 14 : 24;
        int bodyBottom = panelHeight - 36;
        int firstY = compact ? 64 : 78;
        int gap = compact ? Math.clamp((bodyBottom - firstY) / 4, 18, 28) : 35;
        int btnH = compact ? Math.clamp(gap - 3, 16, 24) : 24;
        addCycleButton(startX, firstY, btnH, "screen.academy.darkmatter_creation.part.head",
                editing.head(), HEADS, value -> replaceParts(
                        value, editing.torso(), editing.limbs(), editing.additional()));
        addCycleButton(startX, firstY + gap, btnH, "screen.academy.darkmatter_creation.part.torso",
                editing.torso(), TORSOS, value -> replaceParts(
                        editing.head(), value, editing.limbs(), editing.additional()));
        addCycleButton(startX, firstY + gap * 2, btnH, "screen.academy.darkmatter_creation.part.limbs",
                editing.limbs(), LIMBS, value -> replaceParts(
                        editing.head(), editing.torso(), value, editing.additional()));
        addCycleButton(startX, firstY + gap * 3, btnH, "screen.academy.darkmatter_creation.part.additional",
                editing.additional(), ADDITIONAL,
                value -> replaceParts(editing.head(), editing.torso(), editing.limbs(), value));
    }

    private void buildPhaseTab() {
        int startX = compact ? 14 : 24;
        int bodyBottom = panelHeight - 48;
        int firstY = compact ? 63 : 75;
        int gap = compact ? Math.clamp((bodyBottom - firstY) / 4, 18, 31) : 40;
        addPhaseSlider(startX, firstY, tr("screen.academy.darkmatter_creation.part.head"),
                editing.headAlpha(), 0);
        addPhaseSlider(startX, firstY + gap, tr("screen.academy.darkmatter_creation.part.torso"),
                editing.torsoAlpha(), 1);
        addPhaseSlider(startX, firstY + gap * 2, tr("screen.academy.darkmatter_creation.part.limbs"),
                editing.limbsAlpha(), 2);
        addPhaseSlider(startX, firstY + gap * 3,
                tr("screen.academy.darkmatter_creation.part.additional"),
                editing.additionalAlpha(), 3);
        addLabelLiteral(tr("screen.academy.darkmatter_creation.phase_pool",
                snapshot.abilityLevel * 50), startX, Math.min(panelHeight - 46, firstY + gap * 4));
    }

    private void buildModulesTab() {
        int marginX = compact ? 14 : 24;
        var columns = compact ? 3 : 2;
        var columnWidth = Math.max(48, (panelWidth - marginX * 2 - (columns - 1) * 6) / columns);
        int bodyBottom = panelHeight - 48;
        int startY = compact ? 64 : 73;
        var rowGap = compact ? Math.clamp((bodyBottom - startY) / 3, 19, 28) : 35;
        int btnH = compact ? Math.clamp(rowGap - 3, 16, 21) : 21;
        for (var i = 0; i < MODULES.length; i++) {
            var module = MODULES[i];
            var enabled = editing.modules().contains(module);
            var x = marginX + (i % columns) * (columnWidth + 6);
            var y = startY + (i / columns) * rowGap;
            addButton(x, y, columnWidth, btnH,
                    fit(tr("screen.academy.darkmatter_creation.module_entry",
                            moduleName(module), moduleCost(module)), columnWidth - 8),
                    () -> toggleModule(module), enabled, false);
            moduleHoverTargets.add(new ModuleHoverTarget(x, y, columnWidth, btnH, module));
        }
        addLabelLiteral(tr("screen.academy.darkmatter_creation.module_budget",
                        editing.moduleCost(), editing.moduleBudget()),
                marginX, compact ? panelHeight - 46 : 222);
    }

    private void buildSummonedTab() {
        var roster = snapshot.roster;
        int marginX = compact ? 14 : 24;
        int dismantleW = Math.clamp(panelWidth / 4, 54, 82);
        var rowsPerPage = compact ? Math.clamp((panelHeight - 104) / 30, 1, 4) : 6;
        var from = Math.min(roster.size(), rosterPage * rowsPerPage);
        var to = Math.min(roster.size(), from + rowsPerPage);
        if (roster.isEmpty()) addLabel("screen.academy.darkmatter_creation.empty", marginX, 82, "");
        for (var i = from; i < to; i++) {
            var entry = roster.get(i);
            var rowY = 66 + (i - from) * 30;
            addRule(marginX, rowY + 24, panelWidth - marginX * 2, 1,
                    AddonResources.ui.darkmatter_creation.divider);
            var dimension = dimensionName(entry.dimension());
            var position = entry.loaded()
                    ? (entry.distance() < 0 ? dimension
                    : tr("screen.academy.darkmatter_creation.roster.distance",
                    String.format("%.1f", entry.distance())))
                    : tr("screen.academy.darkmatter_creation.roster.unloaded", dimension);
            var rowText = tr("screen.academy.darkmatter_creation.roster.row",
                    entry.name(), Math.round(entry.health()), Math.round(entry.maxHealth()),
                    position, entry.investment(), entry.slot() + 1);
            addLabelLiteral(font.plainSubstrByWidth(rowText, Math.max(32, panelWidth - marginX * 2 - dismantleW - 8)), marginX, rowY + 6);
            addButton(panelWidth - marginX - dismantleW, rowY, dismantleW, 20,
                    tr("screen.academy.darkmatter_creation.dismantle"),
                    () -> MisakaNetworkClient.send(
                            new DarkmatterCreation.DismantlePacket(false, entry.uuid())),
                    false, true);
        }
        var controlsY = panelHeight - 28;
        addButton(marginX, controlsY, 26, 18, "<", () -> {
            rosterPage = Math.max(0, rosterPage - 1);
            rebuild();
        }, false, false);
        addButton(marginX + 30, controlsY, 26, 18, ">", () -> {
            rosterPage = Math.clamp((roster.size() - 1) / rowsPerPage, 0, rosterPage + 1);
            rebuild();
        }, false, false);
        int dismantleAllW = Math.clamp(panelWidth - marginX * 2 - 64, 76, 132);
        addButton(panelWidth - marginX - dismantleAllW, controlsY, dismantleAllW, 18,
                tr("screen.academy.darkmatter_creation.dismantle_all"),
                () -> MisakaNetworkClient.send(new DarkmatterCreation.DismantlePacket(true, null)),
                false, true);
    }

    private void addCycleButton(int x, int y, int height, String labelKey, String current, String[] values,
                                Consumer<String> setter) {
        addButton(x, y, compact ? panelWidth - x * 2 : 300, height,
                tr(labelKey) + "  ·  " + partName(current), () -> {
                    setter.accept(values[(indexOf(values, current) + 1) % values.length]);
                    dirty = true;
                    rebuild();
                }, false, false);
        if (!compact) {
            addLabelLiteral(fit(partDescription(current), 292), x + 4, y + 25);
        }
    }

    private void addPhaseSlider(int x, int y, String text, int alpha, int part) {
        var total = Math.max(1, snapshot.abilityLevel * 50);
        var label = addLabelLiteral(phaseLabel(text, alpha, total), x, y);
        var slider = new SeekBarWidget();
        slider.setMin(0);
        slider.setMax(total);
        slider.setBarColors(SkillGuiTokens.SLIDER_TRACK, SkillGuiTokens.SLIDER_FILL);
        slider.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .size(compact ? panelWidth - x * 2 : 300, 7)
                .gravity(Gravity.TOP_LEFT).margin(x, y + 11, 0, 0));
        slider.setOnSeekBarChangeListener(new SeekBarWidget.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBarWidget seekBar, float progress, boolean fromUser) {
                if (!fromUser) return;
                var points = Math.round(progress);
                label.setText(phaseLabel(text, points, total));
                updatePartPhase(part, points);
            }

            @Override
            public void onStartTrackingTouch(SeekBarWidget seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBarWidget seekBar) {
            }
        });
        slider.setProgress(alpha);
        initializedPanel().addChild("phase_" + widgetCounter++, slider);
    }

    private void updatePartPhase(int part, int points) {
        editing = switch (part) {
            case 0 -> copy(editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                    points, editing.torsoAlpha(), editing.limbsAlpha(), editing.additionalAlpha(), editing.modules());
            case 1 -> copy(editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                    editing.headAlpha(), points, editing.limbsAlpha(), editing.additionalAlpha(), editing.modules());
            case 2 -> copy(editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                    editing.headAlpha(), editing.torsoAlpha(), points, editing.additionalAlpha(), editing.modules());
            default -> copy(editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                    editing.headAlpha(), editing.torsoAlpha(), editing.limbsAlpha(), points, editing.modules());
        };
        dirty = true;
    }

    private static String phaseLabel(String label, int alpha, int total) {
        var alphaPercent = Math.round(alpha * 100.0f / total);
        return tr("screen.academy.darkmatter_creation.phase_value",
                label, alphaPercent, 100 - alphaPercent);
    }

    private void addButton(int x, int y, int width, int height, String text,
                                   Runnable action, boolean selected, boolean danger) {
        addButton(x, y, width, height, text, action, selected, danger, false);
    }

    private void addButton(int x, int y, int width, int height, String text,
                           Runnable action, boolean selected, boolean danger, boolean primary) {
        var button = new ButtonWidget();
        button.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(width, height)
                .gravity(Gravity.TOP_LEFT).margin(x, y, 0, 0));
        button.setBackground(SkillGuiTokens.planeDrawable(selected, primary, danger));
        button.setSelected(selected);
        button.setOnClickListener(_ -> action.run());
        if (selected) {
            var rail = new FillWidget(ACCENT);
            rail.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                    .size(2, height).gravity(Gravity.CENTER_LEFT));
            button.addChild("rail", rail);
        }
        var label = new TextWidget(text);
        label.setTextSize(SkillGuiTokens.FONT_BODY);
        label.setGravity(Gravity.CENTER);
        label.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .sizeMode(SizeMode.MATCH_PARENT).gravity(Gravity.CENTER));
        button.addChild("label", label);
        initializedPanel().addChild("button_" + widgetCounter++, button);
    }

    private FrameLayoutWidget initializedPanel() {
        return Objects.requireNonNull(panel);
    }

    private void addRule(int x, int y, int width, int height, int color) {
        var rule = new FillWidget(color);
        rule.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(width, height)
                .gravity(Gravity.TOP_LEFT).margin(x, y, 0, 0));
        initializedPanel().addChild("rule_" + widgetCounter++, rule);
    }

    private TextWidget label(String value, int x, int y) {
        var label = new TextWidget(value);
        label.setTextSize(8.0f);
        label.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .gravity(Gravity.TOP_LEFT).margin(x, y, 0, 0));
        initializedPanel().addChild("label_" + widgetCounter++, label);
        return label;
    }

    private void addLabel(String key, int x, int y, String suffix) {
        addLabelLiteral(tr(key) + suffix, x, y);
    }

    private TextWidget addLabelLiteral(String value, int x, int y) {
        return label(value, x, y);
    }

    private static String tr(String key) {
        return Component.translatable(key).getString();
    }

    private static String tr(String key, Object... arguments) {
        return Component.translatable(key, arguments).getString();
    }

    private String fit(String value, int width) {
        return font.plainSubstrByWidth(value, Math.max(1, width));
    }

    private static String partName(String raw) {
        var id = Identifier.tryParse(raw);
        if (id == null) return shortId(raw);
        return DarkmatterCreatureRegistries.part(id)
                .map(type -> localizedOrFallback(type.translationKey(), shortId(raw)))
                .orElseGet(() -> shortId(raw));
    }

    private static String partDescription(String raw) {
        var id = Identifier.tryParse(raw);
        if (id == null) return tr("screen.academy.darkmatter_creation.missing_part", shortId(raw));
        return DarkmatterCreatureRegistries.part(id)
                .map(type -> localizedOrFallback(type.descriptionTranslationKey(),
                        tr("screen.academy.darkmatter_creation.missing_description")))
                .orElseGet(() -> tr("screen.academy.darkmatter_creation.missing_part", shortId(raw)));
    }

    private static String moduleName(String raw) {
        var id = Identifier.tryParse(raw);
        if (id == null) return shortId(raw);
        return DarkmatterCreatureRegistries.module(id)
                .map(type -> localizedOrFallback(type.translationKey(), shortId(raw)))
                .orElseGet(() -> shortId(raw));
    }

    private static String moduleDescription(String raw) {
        var id = Identifier.tryParse(raw);
        if (id == null) return tr("screen.academy.darkmatter_creation.missing_part", shortId(raw));
        return DarkmatterCreatureRegistries.module(id)
                .map(type -> localizedOrFallback(type.descriptionTranslationKey(),
                        tr("screen.academy.darkmatter_creation.missing_description")))
                .orElseGet(() -> tr("screen.academy.darkmatter_creation.error.module", shortId(raw)));
    }

    private static int moduleCost(String raw) {
        var id = Identifier.tryParse(raw);
        return id == null ? 0 : DarkmatterCreatureRegistries.module(id)
                .map(DarkmatterCreatureModuleType::budgetCost).orElse(0);
    }

    private static String localizedOrFallback(String key, String fallback) {
        var localized = I18n.get(key);
        return localized.equals(key) ? fallback : localized;
    }

    private static String dimensionName(String raw) {
        var id = Identifier.tryParse(raw);
        if (id == null) return raw;
        return localizedOrFallback("dimension." + id.getNamespace() + "." + id.getPath(), raw);
    }

    private String validationError(String error) {
        if (error.startsWith("module_budget:")) {
            var values = error.substring("module_budget:".length()).split("/", 2);
            return tr("screen.academy.darkmatter_creation.error.module_budget",
                    values.length > 0 ? values[0] : "?", values.length > 1 ? values[1] : "?");
        }
        if (error.startsWith("module:")) {
            return tr("screen.academy.darkmatter_creation.error.module",
                    moduleName(error.substring("module:".length())));
        }
        var key = "screen.academy.darkmatter_creation.error." + error;
        return localizedOrFallback(key, error);
    }

    private void selectSlot(int slot) {
        commitName();
        selectedSlot = Math.clamp(slot, 0, 3);
        editing = blueprint(selectedSlot);
        dirty = false;
        summonStatus = null;
        rebuild();
    }

    private DarkmatterCreatureBlueprint blueprint(int slot) {
        if (snapshot.blueprints.size() > slot) return snapshot.blueprints.get(slot).copy();
        return DarkmatterCreatureBlueprint.defaultFor(slot, snapshot.abilityLevel);
    }

    private void commitName() {
        if (nameBox != null && !nameBox.getText().equals(editing.name())) {
            editing = new DarkmatterCreatureBlueprint(nameBox.getText(), editing.investment(),
                    editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                    editing.headAlpha(), editing.torsoAlpha(), editing.limbsAlpha(),
                    editing.additionalAlpha(), editing.modules());
            dirty = true;
        }
    }

    private void changeInvestment(int delta) {
        commitName();
        var value = Math.clamp(editing.investment() + delta, 5, snapshot.abilityLevel * 25);
        editing = new DarkmatterCreatureBlueprint(editing.name(), value, editing.head(),
                editing.torso(), editing.limbs(), editing.additional(), editing.headAlpha(),
                editing.torsoAlpha(), editing.limbsAlpha(), editing.additionalAlpha(), editing.modules());
        dirty = true;
        summonStatus = null;
        rebuild();
    }

    private void replaceParts(String head, String torso, String limbs, String additional) {
        editing = copy(head, torso, limbs, additional, editing.headAlpha(), editing.torsoAlpha(),
                editing.limbsAlpha(), editing.additionalAlpha(), editing.modules());
    }

    private void toggleModule(String module) {
        var values = new ArrayList<>(editing.modules());
        if (!values.remove(module)) values.add(module);
        editing = copy(editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                editing.headAlpha(), editing.torsoAlpha(), editing.limbsAlpha(),
                editing.additionalAlpha(), values);
        dirty = true;
        rebuild();
    }

    private DarkmatterCreatureBlueprint copy(String head, String torso, String limbs, String additional,
                                             int headA, int torsoA, int limbsA, int additionalA,
                                             List<String> modules) {
        return new DarkmatterCreatureBlueprint(editing.name(), editing.investment(), head, torso,
                limbs, additional, headA, torsoA, limbsA, additionalA, modules);
    }

    private void save() {
        commitName();
        if (!editing.validate(snapshot.abilityLevel).isEmpty()) return;
        MisakaNetworkClient.send(new DarkmatterCreation.SaveBlueprintPacket(selectedSlot, editing));
        dirty = false;
    }

    private void saveAndSummon() {
        commitName();
        if (!editing.validate(snapshot.abilityLevel).isEmpty()) return;
        MisakaNetworkClient.send(new DarkmatterCreation.SummonPacket(selectedSlot, editing));
        summonStatus = tr("screen.academy.darkmatter_creation.status.waiting");
        dirty = false;
        rebuild();
    }

    private static int indexOf(String[] values, String value) {
        for (var i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
        return 0;
    }

    private static String shortId(@Nullable String value) {
        if (value == null) return "missing";
        var split = value.indexOf(':');
        return split >= 0 ? value.substring(split + 1) : value;
    }

    private record ModuleHoverTarget(int x, int y, int width, int height, String module) {
    }

    private enum Tab {
        BLUEPRINT("screen.academy.darkmatter_creation.tab.blueprint"),
        PARTS("screen.academy.darkmatter_creation.tab.parts"),
        PHASE("screen.academy.darkmatter_creation.tab.phase"),
        MODULES("screen.academy.darkmatter_creation.tab.modules"),
        SUMMONED("screen.academy.darkmatter_creation.tab.summoned");

        private final String key;

        Tab(String key) {
            this.key = key;
        }
    }
}
