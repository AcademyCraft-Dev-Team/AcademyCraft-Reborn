package org.academy.addon.client.mentalout;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.academy.addon.client.AddonResources;
import org.academy.addon.common.mentalout.control.MentaloutRequestGuard;
import org.academy.addon.common.mentalout.skills.lv5.WideAreaInterference;
import org.academy.addon.registry.AddonSkillSounds;
import org.academy.api.client.ability.program.ProgramUiGraphics;
import org.academy.api.client.gui.chrome.SkillChromeDraw;
import org.academy.api.client.gui.chrome.SkillGuiTokens;
import org.academy.api.client.gui.chrome.SkillTypography;
import org.academy.api.client.gui.event.MouseButtonEvent;
import org.academy.api.client.gui.layout.SizeMode;
import org.academy.api.client.gui.render.Canvas;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.widget.AbstractWidget;
import org.academy.api.client.gui.widget.FrameLayoutWidget;
import org.academy.api.client.gui.widget.TextInputWidget;
import org.academy.api.client.gui.widget.TextWidget;
import org.academy.api.client.gui.widget.Widget;
import org.academy.api.client.input.KeyEvent;
import org.academy.api.client.render.gpu.GpuTextureView;
import org.academy.api.client.resources.sounds.SkillSoundClient;
import org.academy.api.common.entitycontrol.BlockWorkRegion;
import org.academy.api.common.entitycontrol.MentalRosterRole;
import org.academy.api.common.entitycontrol.WorkSelection;
import org.academy.api.common.entitycontrol.WorkSettings;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

import java.util.*;

public final class WideAreaInterferenceScreen extends UiScreen {
    private static final int PANEL = SkillGuiTokens.SURFACE_PANEL;
    private static final int PANEL_SOFT = SkillGuiTokens.SURFACE_PANEL_SOFT;
    private static final int ROW = SkillGuiTokens.SURFACE_ROW;
    private static final int ROW_HOVER = SkillGuiTokens.CONTROL_HOVER;
    private static final int ROW_SELECTED = SkillGuiTokens.CONTROL_SELECTED;
    private static final int PRIMARY = SkillGuiTokens.TEXT_PRIMARY;
    private static final int SECONDARY = SkillGuiTokens.TEXT_SECONDARY;
    private static final int DISABLED = SkillGuiTokens.TEXT_DISABLED;
    private static final int SELECTION = AddonResources.ACCENT_MENTALOUT;
    private static final int CONTROLLED = 0xFFFF7A18;
    private static final float DESIGN_WIDTH = 960.0f;
    private static final float DESIGN_HEIGHT = 540.0f;
    private static final Rect EMPTY_RECT = new Rect(0, 0, 0, 0);
    private static final String[] OPERATION_LABELS = {
            "screen.academy.wide_area_interference.move",
            "screen.academy.wide_area_interference.misidentification",
            "screen.academy.wide_area_interference.stupor",
            "screen.academy.wide_area_interference.impression",
            "screen.academy.wide_area_interference.work",
            "screen.academy.wide_area_interference.coordinated_empower",
            "screen.academy.wide_area_interference.wide_area_empower"
    };

    private final LinkedHashSet<UUID> selectedTargets = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> viewedTargets = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> pendingSelection = new LinkedHashSet<>();
    private final boolean[] movementKeys = new boolean[4];
    private final boolean[] zoomKeys = new boolean[2];
    private final boolean[] turnKeys = new boolean[2];
    private int enrollmentTimeout;
    private @Nullable String hoverText;
    private int rosterScroll;
    private int rosterFilter;
    private Rect panel = EMPTY_RECT;
    private Rect roster = EMPTY_RECT;
    private Rect display = EMPTY_RECT;
    private Rect controls = EMPTY_RECT;
    private Rect selectAllButton = EMPTY_RECT;
    private Rect viewModeButton = EMPTY_RECT;
    private Rect[] actionButtons = new Rect[0];
    private @Nullable OverlaySurface overlaySurface;
    private @Nullable LayoutKey layout;
    private float uiScale;
    private float bodyFontSize;
    private float captionFontSize;
    private float headingFontSize;
    private int gap;
    private int inset;
    private int headerHeight;
    private int rowHeight;
    private int rosterFooterHeight;
    private int controlsFooterHeight;
    private int controlsHeaderHeight;
    private WideAreaInterference.@Nullable Action armedAction;
    private DragMode dragMode = DragMode.NONE;
    private double dragStartX;
    private double dragStartY;
    private double dragEndX;
    private double dragEndY;
    private boolean additiveSelection;
    private boolean subtractSelection;
    private @Nullable Direction resizeFace;
    private @Nullable RtsWorkBox beforeResize;
    private double resizeRemainder;
    private double selectionPlaneY;
    private @Nullable BlockPos regionFirst;
    private @Nullable BlockPos regionLast;
    private int regionHeight = 1;
    private int regionVerticalOffset;
    private boolean workOpen;
    private int workPage;
    private int workScroll;
    private int workQueryTicks;
    private Set<UUID> queriedSelection = Set.of();
    private Rect workPanel = EMPTY_RECT;
    private @Nullable TextInputWidget workFilter;
    private List<TextInputWidget> workCoordinates = List.of();
    private boolean editingVertices;
    private boolean fillingCoordinates;
    private WorkSettings.MiningReach workReach = WorkSettings.MiningReach.ADAPTIVE;
    private WorkSettings.Mode workMode = WorkSettings.Mode.FARMING;
    private boolean workRepeat = true;
    private boolean workHarvest = true;
    private boolean workReplant = true;
    private boolean workDenyList;
    private @Nullable BlockPos workFirst;
    private @Nullable BlockPos workLast;
    private @Nullable BlockPos workInput;
    private @Nullable BlockPos workOutput;
    private @Nullable String pickingWorkPoint;
    private String workError = "";

    public WideAreaInterferenceScreen() {
        super(Component.translatable("screen.academy.wide_area_interference.title"));
    }

    @Override
    protected void onInit() {
        layout = null;
        updateLayout();
        overlaySurface = new OverlaySurface();
        overlaySurface.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                .sizeMode(SizeMode.MATCH_PARENT));
        getRoot().addChild("wide_area_interference_overlay", overlaySurface);
        workFilter = new TextInputWidget(4096);
        workFilter.setTextSize(bodyFontSize);
        workFilter.setBackground(null);
        workFilter.setHint("minecraft:iron_ore, #minecraft:logs");
        workFilter.setClearWhenEnter(false);
        getRoot().addChild("work_filter", workFilter);
        var coordinates = new ArrayList<TextInputWidget>(6);
        for (int index = 0; index < 6; index++) {
            var field = new TextInputWidget(12);
            field.setBackground(null);
            field.setClearWhenEnter(false);
            field.setOnTextChanged(ignored -> { if (!fillingCoordinates) applyVertexFields(); });
            coordinates.add(field);
            getRoot().addChild("work_coordinate_" + index, field);
        }
        workCoordinates = List.copyOf(coordinates);
        WorkOrderClientState.clear();
        WideAreaInterferenceClientState.open();
        layout = null;
        updateLayout();
    }

    private record LayoutKey(int width, int height, boolean workOpen, boolean panelVisible, int page, boolean editing) {}

    private boolean workPanelVisible() {
        return workOpen && WideAreaInterferenceClientState.isRtsView()
                && armedAction == null && pickingWorkPoint == null && dragMode != DragMode.RESIZE
                && dragMode != DragMode.HIDE;
    }

    private void updateLayout() {
        var next = new LayoutKey(width, height, workOpen, workPanelVisible(), workPage, editingVertices);
        if (next.equals(layout)) return;
        layout = next;
        uiScale = Math.clamp(Math.min(width / DESIGN_WIDTH, height / DESIGN_HEIGHT), 0.65f, 1.35f);
        bodyFontSize = SkillTypography.clampedFontSize(SkillGuiTokens.FONT_BODY, uiScale, 7.0f);
        captionFontSize = SkillTypography.clampedFontSize(SkillGuiTokens.FONT_CAPTION, uiScale, SkillGuiTokens.FONT_MIN_READABLE);
        headingFontSize = SkillTypography.clampedFontSize(SkillGuiTokens.FONT_HEADING, uiScale, 7.75f);
        gap = scaled(4.0f);
        inset = scaled(8.0f);
        headerHeight = scaled(22.0f);
        rowHeight = Math.max(scaled(22.0f), 4 + (int) Math.ceil(
                TextWidget.Companion.getTextHeight("Ag", bodyFontSize)
                        + TextWidget.Companion.getTextHeight("Ag", captionFontSize)));
        var actionHeight = scaled(20.0f);
        rosterFooterHeight = scaled(17.0f);
        controlsFooterHeight = scaled(16.0f);
        controlsHeaderHeight = scaled(19.0f);

        var margin = scaled(8.0f);
        var outerWidth = Math.max(1, width - margin * 2);
        var outerHeight = Math.max(1, height - margin * 2);
        panel = new Rect((width - outerWidth) / 2, (height - outerHeight) / 2, outerWidth, outerHeight);
        var contentY = panel.y + headerHeight;
        var contentHeight = Math.max(1, panel.height - headerHeight);
        var rosterWidth = Math.clamp(
                Math.round(outerWidth * 0.165f),
                scaled(132.0f),
                scaled(180.0f)
        );
        rosterWidth = Math.clamp(roleStripWidth(), rosterWidth, Math.max(rosterWidth, outerWidth / 3));
        var minRosterWidth = Math.min(rosterWidth, scaled(84.0f));
        rosterWidth = Math.clamp(outerWidth - scaled(180.0f), minRosterWidth, rosterWidth);
        roster = new Rect(panel.x, contentY, rosterWidth, contentHeight);
        var rightX = roster.right() + gap;
        var rightWidth = Math.max(1, panel.right() - rightX);
        var actionColumns = calculateActionColumns(rightWidth);
        var actionRows = (OPERATION_LABELS.length + actionColumns - 1) / actionColumns;
        var controlsHeight = controlsHeaderHeight
                + actionRows * actionHeight + Math.max(0, actionRows - 1) * gap
                + controlsFooterHeight;
        display = new Rect(rightX, contentY, rightWidth,
                Math.max(1, contentHeight - controlsHeight - gap));
        controls = new Rect(rightX, display.bottom() + gap, rightWidth, controlsHeight);

        var selectAllWidth = Math.clamp(
                Math.round(TextWidget.Companion.getTextWidth(
                        Component.translatable("screen.academy.wide_area_interference.select_all").getString(),
                        bodyFontSize)) + scaled(12.0f),
                scaled(34.0f),
                Math.max(scaled(34.0f), roster.width / 2)
        );
        selectAllButton = new Rect(
                roster.right() - inset - selectAllWidth,
                roster.y + scaled(3.0f),
                selectAllWidth,
                scaled(16.0f)
        );
        var switchWidth = Math.clamp(
                Math.round(Math.max(
                        TextWidget.Companion.getTextWidth(Component.translatable(
                                "screen.academy.wide_area_interference.switch.target").getString(), bodyFontSize),
                        TextWidget.Companion.getTextWidth(Component.translatable(
                                "screen.academy.wide_area_interference.switch.rts").getString(), bodyFontSize)
                )) + scaled(14.0f),
                scaled(72.0f),
                Math.max(scaled(72.0f), display.width / 2)
        );
        viewModeButton = new Rect(
                display.x + scaled(5.0f),
                display.y + scaled(5.0f),
                switchWidth,
                scaled(18.0f)
        );

        var actionY = controls.y + controlsHeaderHeight;
        var available = Math.max(1, controls.width - inset * 2);
        actionButtons = new Rect[OPERATION_LABELS.length];
        for (var index = 0; index < actionButtons.length; index++) {
            var column = index % actionColumns;
            var row = index / actionColumns;
            var x = controls.x + inset + distributedStart(available, actionColumns, column);
            var nextX = controls.x + inset + distributedStart(available, actionColumns, column + 1);
            actionButtons[index] = new Rect(
                    x,
                    actionY + row * (actionHeight + gap),
                    Math.max(1, nextX - x - (column == actionColumns - 1 ? 0 : gap)),
                    actionHeight
            );
        }

        var maxWorkWidth = scaled(250);
        var minWorkWidth = Math.min(maxWorkWidth, scaled(160));
        var workWidth = Math.clamp(display.width / 2, minWorkWidth, maxWorkWidth);
        var workTop = display.y + Math.clamp(panel.bottom() - display.y - gap - scaled(230), 0, scaled(30));
        var maxWorkHeight = panel.bottom() - workTop - gap;
        var minWorkHeight = Math.min(maxWorkHeight, scaled(230));
        var workHeight = Math.clamp(display.height - scaled(34), minWorkHeight, maxWorkHeight);
        workPanel = new Rect(display.right() - workWidth - gap, workTop, workWidth, Math.max(1, workHeight));

        var viewportRight = workOpen ? workPanel.x - gap : display.right();
        WideAreaInterferenceClientState.setViewportCenter((display.x + viewportRight) / 2.0,
                display.y + display.height / 2.0, width, height);
        if (workFilter != null) {
            var editable = layout.panelVisible && workPage == 3;
            workFilter.setVisibility(editable ? Widget.Visibility.VISIBLE : Widget.Visibility.GONE);
            workFilter.setEnabled(editable);
            if (!editable) workFilter.setFocused(false);
            workFilter.setTextSize(bodyFontSize);
            workFilter.setLayoutParams(new FrameLayoutWidget.LayoutParams()
                    .width(workPanel.width - inset * 2).height(scaled(22))
                    .marginLeft(workPanel.x + inset).marginTop(workPanel.y + scaled(80)));
        }
        for (int index = 0; index < workCoordinates.size(); index++) {
            var field = workCoordinates.get(index);
            var editable = layout.panelVisible && workPage == 1 && editingVertices;
            field.setVisibility(editable ? Widget.Visibility.VISIBLE : Widget.Visibility.GONE);
            field.setEnabled(editable);
            if (!editable) field.setFocused(false);
            field.setTextSize(bodyFontSize);
            var bounds = coordinateBounds(index);
            field.setLayoutParams(new FrameLayoutWidget.LayoutParams().width(bounds.width).height(bounds.height)
                    .marginLeft(bounds.x).marginTop(bounds.y));
        }
    }

    private int roleStripWidth() {
        var roles = MentalRosterRole.values();
        float filterWidth = TextWidget.Companion.getTextWidth(roleLabel("all").getString(), captionFontSize);
        float assignWidth = 0;
        for (var role : roles) {
            var label = roleLabel(role.id());
            var assign = Component.translatable("screen.academy.wide_area_interference.role.assign", label);
            filterWidth = Math.max(filterWidth, TextWidget.Companion.getTextWidth(label.getString(), captionFontSize));
            assignWidth = Math.max(assignWidth, TextWidget.Companion.getTextWidth(assign.getString(), captionFontSize));
        }
        return 4 + Math.max((roles.length + 1) * (4 + (int) Math.ceil(filterWidth)),
                roles.length * (4 + (int) Math.ceil(assignWidth)));
    }

    private int calculateActionColumns(int controlsWidth) {
        var minimumWidth = scaled(52.0f);
        for (var key : OPERATION_LABELS) {
            minimumWidth = Math.max(minimumWidth,
                    Math.round(TextWidget.Companion.getTextWidth(
                            Component.translatable(key).getString(), bodyFontSize)) + scaled(18.0f));
        }
        var available = Math.max(1, controlsWidth - inset * 2);
        if (available >= minimumWidth * OPERATION_LABELS.length + gap * (OPERATION_LABELS.length - 1)) return OPERATION_LABELS.length;
        if (available >= minimumWidth * 3 + gap * 2) return 3;
        return 2;
    }

    private int distributedStart(int available, int columns, int column) {
        var gapWidth = gap * Math.max(0, columns - 1);
        var contentWidth = Math.max(columns, available - gapWidth);
        return column * contentWidth / columns + Math.min(column, columns - 1) * gap;
    }

    private int scaled(float designPixels) {
        return Math.max(1, Math.round(designPixels * uiScale));
    }

    void updateCamera(double seconds) {
        if (dragMode != DragMode.NONE || hasFocusedWorkInput() || !Objects.requireNonNull(minecraft).isWindowActive()) return;
        WideAreaInterferenceClientState.move(
                (movementKeys[0] ? 1 : 0) - (movementKeys[1] ? 1 : 0),
                (movementKeys[3] ? 1 : 0) - (movementKeys[2] ? 1 : 0),
                (turnKeys[1] ? 1 : 0) - (turnKeys[0] ? 1 : 0),
                controlDown() ? 0 : (zoomKeys[1] ? 1 : 0) - (zoomKeys[0] ? 1 : 0), seconds);
    }

    private void releaseCameraKeys() {
        Arrays.fill(movementKeys, false);
        Arrays.fill(zoomKeys, false);
        Arrays.fill(turnKeys, false);
    }

    @Override
    public void tick() {
        super.tick();
        if (!Objects.requireNonNull(minecraft).isWindowActive()) releaseCameraKeys();
        WideAreaInterferenceClientState.tick();

        var entries = MentaloutRosterClientState.snapshot().entries();
        var rosterIds = MentaloutRosterClientState.controlledIds();
        selectedTargets.retainAll(rosterIds);
        viewedTargets.retainAll(rosterIds);
        if (!pendingSelection.isEmpty() && --enrollmentTimeout <= 0) pendingSelection.clear();
        for (var iterator = pendingSelection.iterator(); iterator.hasNext();) {
            var id = iterator.next();
            if (rosterIds.contains(id)) {
                selectedTargets.add(id);
                iterator.remove();
            }
        }
        syncViewedTargets(entries);
        if (workOpen && (!queriedSelection.equals(selectedTargets) || ++workQueryTicks >= 40)) {
            if (!queriedSelection.equals(selectedTargets)) WorkOrderClientState.clear();
            queriedSelection = Set.copyOf(selectedTargets);
            workQueryTicks = 0;
            issue(WideAreaInterference.Action.QUERY_WORK, BlockPos.ZERO, BlockPos.ZERO, null);
        }
    }

    private void syncViewedTargets(List<MentaloutRosterClientState.Entry> entries) {
        WideAreaInterferenceClientState.setViewedTargets(entries.stream()
                .filter(entry -> viewedTargets.contains(entry.targetUuid()))
                .limit(WideAreaInterferenceClientState.MAX_TARGET_VIEWS)
                .toList());
    }

    private @Nullable AABB selectionBounds() {
        if (regionFirst == null || regionLast == null) return null;
        return WorkSelection.bounds(regionFirst, regionLast, regionHeight, regionVerticalOffset);
    }

    private void syncWorldState() {
        if (dragMode == DragMode.SELECT && !isClick()) {
            var preview = additiveSelection ? new HashSet<>(selectedTargets) : new HashSet<UUID>();
            for (var entity : marqueeEntities()) {
                if (subtractSelection) preview.remove(entity.getUUID());
                else preview.add(entity.getUUID());
            }
            WideAreaInterferenceClientState.setSelectedTargets(preview);
        } else {
            WideAreaInterferenceClientState.setSelectedTargets(selectedTargets);
        }
        WideAreaInterferenceClientState.setSelectionPreview(
                dragMode != DragMode.HIDE && dragMode != DragMode.REGION
                        ? workOpen && workFirst != null && workLast != null
                        ? new AABB(workFirst.getX(), workFirst.getY(), workFirst.getZ(),
                        workLast.getX() + 1, workLast.getY() + 1, workLast.getZ() + 1) : null
                        : selectionBounds());
    }

    private void updateSelectionEnd(double x, double y) {
        if (dragMode != DragMode.REGION && dragMode != DragMode.HIDE || regionFirst == null) return;
        var point = WorkSelection.intersectHorizontal(Objects.requireNonNull(minecraft).gameRenderer.getMainCamera().getPosition(),
                rayDirection(x, y), selectionPlaneY);
        if (point != null) {
            regionLast = RtsWorkBox.corner(regionFirst, point, dragMode == DragMode.HIDE);
            regionHeight = Math.min(regionHeight, maxRegionHeight());
            clampRegionVerticalOffset();
        }
    }

    private int maxRegionHeight() {
        if (dragMode == DragMode.HIDE) return 32;
        var sizes = regionDimensions();
        return Math.min(BlockWorkRegion.MAX_AXIS_LENGTH, BlockWorkRegion.MAX_VOLUME / (sizes[0] * sizes[2]));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(
            GuiGraphics graphics,
            int mouseX,
            int mouseY,
            float partialTick
    ) {
        updateLayout();
        syncWorldState();
        if (WideAreaInterferenceClientState.isTargetView()) renderPlayerBackground(graphics);
        graphics.fill(panel.x, panel.y, panel.right(), panel.bottom(), 0x26000000);
        if (WideAreaInterferenceClientState.isTargetView()) {
            graphics.fill(display.x, display.y, display.right(), display.bottom(), 0xFF000000);
            renderTargetGridImages(graphics);
        }
        if (overlaySurface != null) overlaySurface.invalidate();
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private final class OverlaySurface extends AbstractWidget {
        @Override
        protected void renderInternal(Canvas context) {
            super.renderInternal(context);
            var window = Objects.requireNonNull(minecraft).getWindow();
            var mouseX = (int) Math.round(minecraft.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth());
            var mouseY = (int) Math.round(minecraft.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight());
            renderOverlay(new ProgramUiGraphics(context), mouseX, mouseY);
        }
    }

    private void renderOverlay(ProgramUiGraphics graphics, int mouseX, int mouseY) {
        hoverText = null;
        graphics.fill(roster.x, roster.y, roster.right(), roster.bottom(), PANEL);
        graphics.fill(controls.x, controls.y, controls.right(), controls.bottom(), PANEL);
        graphics.fill(panel.x, panel.y, panel.right(), panel.y + headerHeight, PANEL_SOFT);
        SkillChromeDraw.drawTerminalFrame(graphics, panel.x, panel.y, panel.width, panel.height, 0x00000000);
        SkillChromeDraw.strokeRectExact(graphics, display.x, display.y, display.width, display.height, SkillGuiTokens.BORDER_OUTER);
        graphics.fill(roster.right(), roster.y, roster.right() + 1, roster.bottom(), SkillGuiTokens.DIVIDER_INNER);
        graphics.fill(controls.x, controls.y, controls.right(), controls.y + 1, SkillGuiTokens.DIVIDER_INNER);
        SkillChromeDraw.drawTitleAccentTick(graphics, panel.x + inset, panel.y + Math.max(3, (headerHeight - 10) / 2), 10, SELECTION);
        graphics.fill(panel.x + inset, panel.y + headerHeight - 1,
                panel.right() - inset, panel.y + headerHeight, SkillGuiTokens.DIVIDER_STRONG);
        centeredText(graphics, title.getString(), panel.x + panel.width / 2.0f,
                panel.y + centeredTextY(headerHeight, headingFontSize), PRIMARY,
                headingFontSize, panel.width - inset * 2);

        if (WideAreaInterferenceClientState.isTargetView()) renderTargetGridOverlay(graphics);
        renderRoster(graphics, mouseX, mouseY);
        renderDisplayOverlay(graphics, mouseX, mouseY);
        renderControls(graphics, mouseX, mouseY);
        if (workPanelVisible()) renderWorkPanel(graphics, mouseX, mouseY);
        if (pickingWorkPoint != null) {
            text(graphics, workText("pick_container"), display.x + inset, display.bottom() - scaled(14),
                    PRIMARY, bodyFontSize, display.width - inset * 2);
        }
        if (hoverText != null && dragMode == DragMode.NONE) renderHoverText(graphics, mouseX, mouseY);
    }

    private void renderHoverText(ProgramUiGraphics graphics, int mouseX, int mouseY) {
        var lines = ProgramUiGraphics.wrap(hoverText, Math.clamp(width - 16, 1, scaled(310)), bodyFontSize);
        int lineHeight = (int) Math.ceil(TextWidget.Companion.getTextHeight("Ag", bodyFontSize)) + 2;
        int w = lines.stream().mapToInt(line -> (int) Math.ceil(
                TextWidget.Companion.getTextWidth(line, bodyFontSize))).max().orElse(0) + 10;
        int h = lineHeight * lines.size() + 4;
        int x = Math.clamp(mouseX + 8, 2, Math.max(2, width - w - 2));
        int y = mouseY + h + 10 > height ? Math.max(2, mouseY - h - 5) : mouseY + 8;
        graphics.fill(x, y, x + w, y + h, 0xDA101214);
        for (int i = 0; i < lines.size(); i++) {
            text(graphics, lines.get(i), x + 5, y + 2 + i * lineHeight, PRIMARY, bodyFontSize, w - 10);
        }
    }

    private void renderRoster(ProgramUiGraphics graphics, int mouseX, int mouseY) {
        if (roster.contains(mouseX, mouseY)) {
            if (mouseY < roster.y + headerHeight) {
                hoverText = Component.translatable("screen.academy.wide_area_interference.roster").getString();
            } else if (mouseY >= roster.bottom() - rosterFooterHeight) {
                hoverText = Component.translatable("screen.academy.wide_area_interference.selected",
                        selectedTargets.size()).getString();
            }
        }
        text(graphics,
                Component.translatable("screen.academy.wide_area_interference.roster").getString(),
                roster.x + scaled(5.0f),
                roster.y + centeredTextY(headerHeight, bodyFontSize),
                PRIMARY,
                bodyFontSize,
                Math.max(1, selectAllButton.x - roster.x - scaled(8.0f)));
        button(graphics, selectAllButton,
                Component.translatable("screen.academy.wide_area_interference.select_all"),
                mouseX, mouseY, true, false);
        var entries = visibleRoster();
        renderRoleControls(graphics, mouseX, mouseY);
        var listTop = rosterListTop();
        var listBottom = roster.bottom() - rosterFooterHeight;
        var visible = rosterVisibleRows();
        rosterScroll = Mth.clamp(rosterScroll, 0, maxRosterScroll(entries.size()));
        graphics.enableScissor(roster.x + 2, listTop, roster.right() - 2, listBottom);
        if (entries.isEmpty()) {
            wrappedText(graphics,
                    Component.translatable("screen.academy.wide_area_interference.roster.empty").getString(),
                    roster.x + inset,
                    listTop + inset,
                    captionFontSize,
                    roster.width - inset * 2,
                    scaled(8.0f));
        }
        for (var visualRow = 0; visualRow < visible && rosterScroll + visualRow < entries.size(); visualRow++) {
            var entry = entries.get(rosterScroll + visualRow);
            var bounds = rowBounds(visualRow);
            var selected = selectedTargets.contains(entry.targetUuid());
            var hover = bounds.contains(mouseX, mouseY);
            graphics.fill(bounds.x, bounds.y, bounds.right(), bounds.bottom(),
                    selected ? ROW_SELECTED : hover ? ROW_HOVER : ROW);
            if (selected) graphics.fill(bounds.x, bounds.y, bounds.x + 2, bounds.bottom(), SELECTION);
            var remove = removeButton(bounds);
            var eye = eyeButton(bounds);
            var textRight = eye.x - 3;
            var nameWidth = Math.max(4, textRight - bounds.x - 7);
            text(graphics,
                    ProgramUiGraphics.fit(entry.displayName(), nameWidth, bodyFontSize),
                    bounds.x + scaled(4.0f),
                    bounds.y + 1,
                    selected ? PRIMARY : SECONDARY,
                    bodyFontSize,
                    nameWidth);
            var coordinates = "[" + entry.blockX() + ", " + entry.blockY() + ", " + entry.blockZ() + "]";
            var status = statusText(entry);
            var detail = coordinates + (status.isEmpty() ? "" : "  " + status);
            if (hover) hoverText = entry.displayName() + "\n" + detail;
            text(graphics,
                    ProgramUiGraphics.fit(detail, nameWidth, captionFontSize),
                    bounds.x + scaled(4.0f),
                    bounds.y + bounds.height - 1 - Math.round(TextWidget.Companion.getTextHeight("Ag", captionFontSize)),
                    entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION)
                            ? CONTROLLED : 0x99FFFFFF,
                    captionFontSize,
                    nameWidth);
            iconButton(graphics, eye, "◉", mouseX, mouseY, viewedTargets.contains(entry.targetUuid()));
            iconButton(graphics, remove, "×", mouseX, mouseY, false);
        }
        graphics.disableScissor();
        text(graphics,
                Component.translatable(
                        "screen.academy.wide_area_interference.selected", selectedTargets.size()).getString(),
                roster.x + scaled(5.0f),
                roster.bottom() - rosterFooterHeight + centeredTextY(rosterFooterHeight, captionFontSize),
                SECONDARY,
                captionFontSize,
                roster.width - scaled(10.0f));
    }

    private void renderRoleControls(ProgramUiGraphics graphics, int mouseX, int mouseY) {
        var roles = MentalRosterRole.values();
        for (int index = 0; index <= roles.length; index++) {
            var label = index == 0 ? "all" : roles[index - 1].id();
            button(graphics, roleBounds(index, roles.length + 1, 0), roleLabel(label),
                    mouseX, mouseY, true, rosterFilter == index);
        }
        for (var role : roles) {
            button(graphics, roleBounds(role.ordinal(), roles.length, 1),
                    Component.translatable("screen.academy.wide_area_interference.role.assign", roleLabel(role.id())),
                    mouseX, mouseY, !selectedTargets.isEmpty(), false);
        }
    }

    private Component roleLabel(String id) {
        return Component.translatable("screen.academy.wide_area_interference.role." + id);
    }

    private Rect roleBounds(int index, int count, int row) {
        var space = roster.width - 4;
        var start = space * index / count;
        return new Rect(roster.x + 2 + start, roster.y + headerHeight + row * scaled(15),
                space * (index + 1) / count - start - 1, scaled(14));
    }

    private int rosterListTop() {
        return roster.y + headerHeight + 2 * scaled(15) + 2;
    }

    private List<MentaloutRosterClientState.Entry> visibleRoster() {
        var entries = MentaloutRosterClientState.snapshot().entries();
        if (rosterFilter == 0) return entries;
        var role = MentalRosterRole.values()[rosterFilter - 1];
        return entries.stream().filter(entry -> MentalRosterRole.fromRosterFlags(entry.flags()) == role).toList();
    }

    private boolean clickRoleControls(double x, double y) {
        var roles = MentalRosterRole.values();
        for (int index = 0; index <= roles.length; index++) {
            if (!roleBounds(index, roles.length + 1, 0).contains(x, y)) continue;
            rosterFilter = index;
            rosterScroll = 0;
            selectedTargets.clear();
            pendingSelection.clear();
            return true;
        }
        for (var role : roles) {
            if (!roleBounds(role.ordinal(), roles.length, 1).contains(x, y)) continue;
            if (!selectedTargets.isEmpty()) {
                var action = switch (role) {
                    case GENERAL -> WideAreaInterference.Action.ROLE_GENERAL;
                    case WORK -> WideAreaInterference.Action.ROLE_WORK;
                    case COMBAT -> WideAreaInterference.Action.ROLE_COMBAT;
                    case GUARD -> WideAreaInterference.Action.ROLE_GUARD;
                };
                issue(action, BlockPos.ZERO, BlockPos.ZERO, null, List.copyOf(selectedTargets));
            }
            return true;
        }
        return false;
    }

    private String statusText(MentaloutRosterClientState.Entry entry) {
        var values = new ArrayList<String>(3);
        if (entry.hasFlag(MentaloutRosterClientState.FLAG_IMPRESSION)) {
            values.add(Component.translatable("screen.academy.wide_area_interference.status.impression").getString());
        }
        if (entry.hasFlag(MentaloutRosterClientState.FLAG_STUPOR)) {
            values.add(Component.translatable("screen.academy.wide_area_interference.status.stupor").getString());
        }
        if (entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION)) {
            values.add(Component.translatable("screen.academy.wide_area_interference.status.misidentification").getString());
        }
        return String.join("/", values);
    }

    private static void drawFrame(GuiGraphics graphics, GpuTextureView texture, int x, int y, int right, int bottom) {
        graphics.flush();
        var pose = graphics.pose().last().pose();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texture.texture().id());
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buffer.addVertex(pose, x, y, 0).setUv(0, 1);
        buffer.addVertex(pose, x, bottom, 0).setUv(0, 0);
        buffer.addVertex(pose, right, bottom, 0).setUv(1, 0);
        buffer.addVertex(pose, right, y, 0).setUv(1, 1);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    private void renderTargetGridImages(GuiGraphics graphics) {
        for (var target : targetTiles()) {
            var tile = target.bounds();
            var texture = WideAreaInterferenceClientState.targetFrame(target.targetId());
            if (texture != null) {
                drawFrame(graphics, texture, tile.x, tile.y, tile.right(), tile.bottom());
            } else {
                graphics.fill(tile.x, tile.y, tile.right(), tile.bottom(), 0xD0000000);
            }
        }
    }

    private void renderTargetGridOverlay(ProgramUiGraphics graphics) {
        var labelHeight = scaled(14.0f);
        for (var target : targetTiles()) {
            var tile = target.bounds();
            border(graphics, tile, 0x99FFFFFF);
            var entry = findEntry(target.targetId());
            if (entry == null) continue;
            graphics.fill(tile.x + 1, tile.bottom() - labelHeight,
                    tile.right() - 1, tile.bottom() - 1, 0xA0000000);
            text(graphics,
                    entry.displayName(),
                    tile.x + scaled(3.0f),
                    tile.bottom() - labelHeight + centeredTextY(labelHeight, captionFontSize),
                    PRIMARY,
                    captionFontSize,
                    tile.width - scaled(6.0f));
        }
    }

    private List<TargetTile> targetTiles() {
        var ids = WideAreaInterferenceClientState.viewedTargets();
        if (ids.isEmpty()) return List.of();
        var count = ids.size();
        var columns = count == 1 ? 1 : count <= 4 ? 2 : 3;
        var rows = (count + columns - 1) / columns;
        var tileWidth = display.width / columns;
        var tileHeight = display.height / rows;
        var tiles = new ArrayList<TargetTile>(count);
        for (var index = 0; index < count; index++) {
            var column = index % columns;
            var row = index / columns;
            var tile = new Rect(
                    display.x + column * tileWidth,
                    display.y + row * tileHeight,
                    column == columns - 1 ? display.right() - display.x - column * tileWidth : tileWidth,
                    row == rows - 1 ? display.bottom() - display.y - row * tileHeight : tileHeight);
            tiles.add(new TargetTile(ids.get(index), tile));
        }
        return List.copyOf(tiles);
    }

    private void renderPlayerBackground(GuiGraphics graphics) {
        graphics.fill(0, 0, width, height, 0xFF000000);
        var texture = WideAreaInterferenceClientState.playerFrame();
        if (texture == null) return;
        drawFrame(graphics, texture, 0, 0, width, height);
    }

    private void renderDisplayOverlay(ProgramUiGraphics graphics, int mouseX, int mouseY) {
        var canSwitch = WideAreaInterferenceClientState.hasTargetViews();
        var key = WideAreaInterferenceClientState.isRtsView()
                ? "screen.academy.wide_area_interference.switch.target"
                : "screen.academy.wide_area_interference.switch.rts";
        button(graphics, viewModeButton, Component.translatable(key), mouseX, mouseY,
                canSwitch || WideAreaInterferenceClientState.isTargetView(),
                WideAreaInterferenceClientState.isTargetView());
        var modeKey = WideAreaInterferenceClientState.isRtsView()
                ? "screen.academy.wide_area_interference.mode.god"
                : "screen.academy.wide_area_interference.mode.target";
        var mode = Component.translatable(modeKey).getString();
        var modeWidth = Math.clamp(display.width / 3, 1,
                Math.round(TextWidget.Companion.getTextWidth(mode, captionFontSize)));
        text(graphics,
                mode,
                display.right() - inset - modeWidth,
                display.y + scaled(10.0f),
                SECONDARY,
                captionFontSize,
                modeWidth);
        if (armedAction != null) {
            var prompt = armedAction == WideAreaInterference.Action.GATHER
                    || armedAction == WideAreaInterference.Action.FARM || armedAction == WideAreaInterference.Action.WORK
                    ? Component.translatable("screen.academy.wide_area_interference.drag_region", regionHeight)
                    : Component.translatable("screen.academy.wide_area_interference.place_target");
            centeredText(graphics,
                    prompt.getString(),
                    display.x + display.width / 2.0f,
                    display.bottom() - scaled(13.0f),
                    PRIMARY,
                    bodyFontSize,
                    display.width - inset * 2);
        }
        if (dragMode == DragMode.SELECT && !isClick()) {
            var marquee = normalizedDrag();
            graphics.fill(marquee.x, marquee.y, marquee.right(), marquee.bottom(), 0x24FFFFFF);
            border(graphics, marquee, subtractSelection ? CONTROLLED : PRIMARY);
        }
        if ((dragMode == DragMode.REGION || dragMode == DragMode.HIDE)
                && regionFirst != null && regionLast != null) {
            var sizes = regionDimensions();
            centeredText(graphics,
                    sizes[0] + " × " + sizes[1] + " × " + sizes[2],
                    display.x + display.width / 2.0f,
                    display.bottom() - scaled(25.0f),
                    PRIMARY,
                    bodyFontSize,
                    display.width - inset * 2);
        }
        if (editableWorkBox()) renderHandles(graphics, mouseX, mouseY);
    }

    private String workText(String key) {
        return Component.translatable("screen.academy.wide_area_interference.work." + key).getString();
    }

    private record WorkButton(Rect bounds, String label, Runnable action) {}

    private List<WorkButton> workButtons() {
        var buttons = new ArrayList<WorkButton>();
        var names = new String[]{"mode", "range", "tasks", "filter"};
        var tabWidth = (workPanel.width - inset * 2) / 4;
        for (int i = 0; i < 4; i++) {
            final int page = i;
            buttons.add(new WorkButton(new Rect(workPanel.x + inset + i * tabWidth,
                    workPanel.y + scaled(23), tabWidth - gap, scaled(18)), workText(names[i]), () -> workPage = page));
        }
        var y = workPanel.y + scaled(47);
        var row = scaled(23);
        if (workPage == 0) {
            for (var mode : WorkSettings.Mode.values()) {
                if (mode.supplyOrder()) continue;
                final var value = mode;
                buttons.add(workButton(y, (workMode == mode ? "> " : "") + workText("mode." + mode.name().toLowerCase(Locale.ROOT)), () -> workMode = value));
                y += row;
            }
            var top = workPanel.y + scaled(47);
            var bottom = workPanel.bottom() - scaled(85);
            var scroll = workScroll * row;
            for (var i = buttons.size() - 1; i >= 4; i--) {
                var entry = buttons.get(i);
                var bounds = new Rect(entry.bounds.x, entry.bounds.y - scroll, entry.bounds.width, entry.bounds.height);
                if (bounds.y < top || bounds.bottom() > bottom) buttons.remove(i);
                else buttons.set(i, new WorkButton(bounds, entry.label, entry.action));
            }
        } else if (workPage == 1) {
            if (editingVertices) {
                buttons.add(workButton(y, workText("back_to_range"), () -> { editingVertices = false; blurWorkInputs(); fillVertexFields(); workError = ""; }));
                for (int i = 0; i < workCoordinates.size(); i++) {
                    final int index = i;
                    var bounds = coordinateBounds(i);
                    buttons.add(new WorkButton(new Rect(bounds.right() + 1, bounds.y, scaled(16), scaled(9)), "+", () -> stepVertex(index, 1)));
                    buttons.add(new WorkButton(new Rect(bounds.right() + 1, bounds.y + scaled(10), scaled(16), scaled(9)), "−", () -> stepVertex(index, -1)));
                }
            } else {
                var half = (workPanel.width - inset * 2 - gap) / 2;
                buttons.add(new WorkButton(new Rect(workPanel.x + inset, y, half, scaled(19)), workText("redraw"),
                        () -> { armedAction = WideAreaInterference.Action.WORK; pickingWorkPoint = null; }));
                buttons.add(new WorkButton(new Rect(workPanel.x + inset + half + gap, y, half, scaled(19)), workText("edit_vertices"),
                        () -> { editingVertices = true; fillVertexFields(); }));
                buttons.add(workButton(y + row, workText("input") + positionText(workInput), () -> { pickingWorkPoint = "input"; armedAction = null; }));
                buttons.add(workButton(y + row * 2, workText("output") + positionText(workOutput), () -> { pickingWorkPoint = "output"; armedAction = null; }));
                buttons.add(workButton(y + row * 3, workText("clear_points"), () -> { workInput = null; workOutput = null; }));
            }
        } else if (workPage == 2) {
            buttons.add(workButton(y, check(workRepeat) + workText("repeat"), () -> workRepeat = !workRepeat));
            buttons.add(workButton(y + row, check(workHarvest) + workText("harvest"), () -> workHarvest = !workHarvest));
            if (workMode == WorkSettings.Mode.FARMING) buttons.add(workButton(y + row * 2,
                    check(workReplant) + workText("replant"), () -> workReplant = !workReplant));
            else if (!workMode.animals() && workMode != WorkSettings.Mode.COLLECT) {
                buttons.add(workButton(y + row * 2, workText("reach." + workReach.name().toLowerCase(Locale.ROOT)),
                        () -> workReach = WorkSettings.MiningReach.values()[(workReach.ordinal() + 1) % WorkSettings.MiningReach.values().length]));
            }
        } else {
            buttons.add(workButton(y, workText(workDenyList ? "deny" : "allow"), () -> workDenyList = !workDenyList));
        }
        var footer = workPanel.bottom() - scaled(81);
        buttons.add(workButton(footer, workText("load"), this::loadWorkSettings));
        var half = (workPanel.width - inset * 2 - gap) / 2;
        buttons.add(new WorkButton(new Rect(workPanel.x + inset, footer + row, half, scaled(19)), workText("start"), this::startWork));
        buttons.add(new WorkButton(new Rect(workPanel.x + inset + half + gap, footer + row, half, scaled(19)), workText("pause"),
                () -> issue(WideAreaInterference.Action.PAUSE_WORK, BlockPos.ZERO, BlockPos.ZERO, null)));
        buttons.add(new WorkButton(new Rect(workPanel.x + inset, footer + row * 2, half, scaled(19)), workText("resume"),
                () -> issue(WideAreaInterference.Action.RESUME_WORK, BlockPos.ZERO, BlockPos.ZERO, null)));
        buttons.add(new WorkButton(new Rect(workPanel.x + inset + half + gap, footer + row * 2, half, scaled(19)), workText("cancel"),
                () -> issue(WideAreaInterference.Action.CANCEL_WORK, BlockPos.ZERO, BlockPos.ZERO, null)));
        return buttons;
    }

    private WorkButton workButton(int y, String label, Runnable action) {
        return new WorkButton(new Rect(workPanel.x + inset, y, workPanel.width - inset * 2, scaled(19)), label, action);
    }

    private static String check(boolean value) { return value ? "[x] " : "[ ] "; }
    private static String positionText(@Nullable BlockPos pos) { return pos == null ? " —" : " " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ(); }

    private void renderWorkPanel(ProgramUiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(workPanel.x, workPanel.y, workPanel.right(), workPanel.bottom(), PANEL);
        graphics.fill(workPanel.x, workPanel.y, workPanel.right(), workPanel.y + 1, PRIMARY);
        text(graphics, workText("title") + " / " + selectedTargets.size(), workPanel.x + inset,
                workPanel.y + scaled(7), PRIMARY, headingFontSize, workPanel.width - inset * 2);
        for (var entry : workButtons()) button(graphics, entry.bounds, Component.literal(entry.label), mouseX, mouseY, true, false);
        if (workPage == 0) {
            text(graphics, workText("scroll_modes"), workPanel.x + inset,
                    workPanel.bottom() - scaled(88), SECONDARY, captionFontSize, workPanel.width - inset * 2);
        }
        if (workPage == 2) {
            text(graphics, workText("equipment_help"), workPanel.x + inset, workPanel.y + scaled(120),
                    SECONDARY, captionFontSize, workPanel.width - inset * 2);
        }
        if (workPage == 1 && editingVertices) {
            for (int index = 0; index < workCoordinates.size(); index++) {
                var bounds = coordinateBounds(index);
                graphics.fill(bounds.x, bounds.y, bounds.right(), bounds.bottom(), ROW);
                text(graphics, (index < 3 ? "A / " : "B / ") + "XYZ".charAt(index % 3), bounds.x,
                        bounds.y - scaled(10), SECONDARY, captionFontSize, bounds.width);
            }
        }
        if (dragMode == DragMode.NONE) WorkOrderClientState.progress().ifPresent(progress ->
                text(graphics, Component.translatable("screen.academy.wide_area_interference.work.progress",
                        progress.completed(), progress.remaining(), progress.blocked()).getString(),
                        display.x + inset, display.bottom() - scaled(28), SECONDARY, captionFontSize,
                        Math.max(1, workPanel.x - display.x - inset)));
        if (workPage == 3) {
            graphics.fill(workPanel.x + inset, workPanel.y + scaled(80), workPanel.right() - inset,
                    workPanel.y + scaled(102), ROW);
            text(graphics, workText("filter_help"), workPanel.x + inset, workPanel.y + scaled(112),
                    SECONDARY, captionFontSize, workPanel.width - inset * 2);
        }
        var state = selectedTargets.isEmpty() ? "none" : WorkOrderClientState.status(selectedTargets.getFirst());
        text(graphics, workText("status." + state), workPanel.x + inset,
                workPanel.bottom() - scaled(13), SECONDARY, captionFontSize, workPanel.width - inset * 2);
        if (workPage == 1 && !editingVertices && workFirst != null && workLast != null && workPanel.height >= scaled(245)) {
            text(graphics, positionText(workFirst) + " →" + positionText(workLast), workPanel.x + inset,
                    workPanel.y + scaled(145), SECONDARY, captionFontSize, workPanel.width - inset * 2);
        }
        if (!workError.isEmpty()) {
            text(graphics, workText(workError), display.x + inset,
                    display.bottom() - scaled(14), PRIMARY, bodyFontSize, Math.max(1, workPanel.x - display.x - inset));
        }
    }

    private Rect coordinateBounds(int index) {
        var cell = (workPanel.width - inset * 2 - gap * 2) / 3;
        return new Rect(workPanel.x + inset + (index % 3) * (cell + gap),
                workPanel.y + scaled(index < 3 ? 82 : 115), Math.max(1, cell - scaled(17)), scaled(19));
    }

    private void blurWorkInputs() {
        if (workFilter != null) workFilter.setFocused(false);
        for (var field : workCoordinates) field.setFocused(false);
    }

    private void fillVertexFields() {
        if (workCoordinates.isEmpty()) return;
        fillingCoordinates = true;
        try {
            for (int index = 0; index < workCoordinates.size(); index++) {
                var pos = index < 3 ? workFirst : workLast;
                var value = pos == null ? "" : Integer.toString(index % 3 == 0 ? pos.getX() : index % 3 == 1 ? pos.getY() : pos.getZ());
                workCoordinates.get(index).setText(value);
            }
        } finally { fillingCoordinates = false; }
    }

    private boolean applyVertexFields() {
        var minecraft = Objects.requireNonNull(this.minecraft);
        if (minecraft.level == null || workCoordinates.isEmpty()) return false;
        try {
            var region = WorkSelection.parseVertices(minecraft.level.dimension().location(),
                    workCoordinates.stream().map(TextInputWidget::getText).toArray(String[]::new),
                    minecraft.level.getMinBuildHeight(), minecraft.level.getMaxBuildHeight());
            if (!minecraft.level.getWorldBorder().isWithinBounds(region.minimum())
                    || !minecraft.level.getWorldBorder().isWithinBounds(region.maximum())) {
                throw new IllegalArgumentException("Coordinates outside world border");
            }
            workFirst = region.minimum();
            workLast = region.maximum();
            workError = "";
            syncWorldState();
            return true;
        } catch (IllegalArgumentException exception) {
            workError = "invalid_vertices";
            return false;
        }
    }

    private void stepVertex(int index, int step) {
        try {
            var value = Integer.parseInt(workCoordinates.get(index).getText().trim());
            workCoordinates.get(index).setText(Integer.toString(Math.addExact(value, step)));
            applyVertexFields();
        } catch (IllegalArgumentException | ArithmeticException exception) { workError = "invalid_vertices"; }
    }

    private void loadWorkSettings() {
        WorkOrderClientState.settings().ifPresent(settings -> {
            workMode = settings.mode(); workRepeat = settings.repeat(); workHarvest = settings.harvest();
            workReplant = settings.replant(); workDenyList = settings.denyList(); workReach = settings.miningReach();
            Objects.requireNonNull(workFilter).setText(String.join(", ", settings.filters()));
            workInput = settings.input().orElse(null); workOutput = settings.output().orElse(null);
            workFirst = WorkOrderClientState.position("first").orElse(null);
            workLast = WorkOrderClientState.position("last").orElse(null);
            fillVertexFields();
        });
    }

    private void startWork() {
        if (editingVertices && !applyVertexFields()) return;
        if (workFirst == null || workLast == null || selectedTargets.isEmpty()) { workError = "need_range"; return; }
        try {
            var filters = Arrays.stream(Objects.requireNonNull(workFilter).getText().split("[,;\\s]+"))
                    .map(String::trim).filter(value -> !value.isEmpty()).distinct().toList();
            var settings = new WorkSettings(workMode, workRepeat, workHarvest, workReplant, workDenyList,
                    filters, Optional.ofNullable(workInput), Optional.ofNullable(workOutput), workReach);
            var json = WorkSettings.CODEC.encodeStart(JsonOps.INSTANCE, settings).getOrThrow().toString();
            issue(WideAreaInterference.Action.WORK, workFirst, workLast, null, List.copyOf(selectedTargets), json);
            workError = "";
            issue(WideAreaInterference.Action.QUERY_WORK, BlockPos.ZERO, BlockPos.ZERO, null);
        } catch (RuntimeException exception) { workError = "invalid_filter"; }
    }

    private void renderControls(ProgramUiGraphics graphics, int mouseX, int mouseY) {
        text(graphics,
                Component.translatable("screen.academy.wide_area_interference.operations").getString(),
                controls.x + inset,
                controls.y + centeredTextY(controlsHeaderHeight, bodyFontSize),
                PRIMARY,
                bodyFontSize,
                controls.width - inset * 2);
        var rtsView = WideAreaInterferenceClientState.isRtsView();
        var actions = operationActions();
        for (var index = 0; index < actionButtons.length; index++) {
            var action = actions[index];
            var enabled = rtsView && (!selectedTargets.isEmpty() || action == WideAreaInterference.Action.WIDE_AREA_EMPOWER);
            button(graphics, actionButtons[index], Component.translatable(OPERATION_LABELS[index]),
                    mouseX, mouseY, enabled, armedAction == action
                            || action == WideAreaInterference.Action.WORK && workOpen);
            text(graphics,
                    Integer.toString(index + 1),
                    actionButtons[index].x + scaled(3.0f),
                    actionButtons[index].y + centeredTextY(actionButtons[index].height, captionFontSize),
                    enabled ? SECONDARY : DISABLED,
                    captionFontSize,
                    scaled(8.0f));
        }
        text(graphics,
                Component.translatable("screen.academy.wide_area_interference.god_only").getString(),
                controls.x + inset,
                controls.bottom() - controlsFooterHeight
                        + centeredTextY(controlsFooterHeight, captionFontSize),
                WideAreaInterferenceClientState.isRtsView() ? SECONDARY : DISABLED,
                captionFontSize,
                controls.width - inset * 2);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        updateLayout();
        var x = event.x();
        var y = event.y();
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT
                && (dragMode != DragMode.NONE || armedAction != null || pickingWorkPoint != null)) {
            cancelGesture();
            return true;
        }
        if (workPanelVisible() && workPanel.contains(x, y)) {
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                if (workPage == 3 && y >= workPanel.y + scaled(80) && y < workPanel.y + scaled(102)) {
                    blurWorkInputs();
                    releaseCameraKeys();
                    return super.mouseClicked(event, doubleClick);
                }
                if (workPage == 1 && editingVertices) {
                    for (int index = 0; index < workCoordinates.size(); index++) if (coordinateBounds(index).contains(x, y)) {
                        blurWorkInputs();
                        releaseCameraKeys();
                        return super.mouseClicked(event, doubleClick);
                    }
                }
                blurWorkInputs();
                for (var entry : workButtons()) if (entry.bounds.contains(x, y)) { entry.action.run(); return true; }
            }
            return true;
        }
        blurWorkInputs();
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (clickRoleControls(x, y)) return true;
            if (selectAllButton.contains(x, y)) {
                visibleRoster()
                        .forEach(entry -> selectedTargets.add(entry.targetUuid()));
                return true;
            }
            var entries = visibleRoster();
            var visualRow = rosterVisualRowAt(entries, x, y);
            if (visualRow >= 0) {
                var entry = entries.get(rosterScroll + visualRow);
                var bounds = rowBounds(visualRow);
                if (eyeButton(bounds).contains(x, y)) toggleViewed(entry);
                else if (removeButton(bounds).contains(x, y)) release(entry.targetUuid());
                else if (doubleClick && WideAreaInterferenceClientState.isRtsView()) {
                    selectedTargets.add(entry.targetUuid());
                    var level = Objects.requireNonNull(minecraft).level;
                    if (level == null) return true;
                    var target = level.getEntity(entry.entityId());
                    if (target != null && target.getUUID().equals(entry.targetUuid())) {
                        WideAreaInterferenceClientState.focusTarget(target);
                    }
                } else toggleSelection(entry.targetUuid());
                return true;
            }
            if (viewModeButton.contains(x, y)) {
                toggleViewMode();
                return true;
            }
            if (WideAreaInterferenceClientState.isRtsView()) {
                var actions = operationActions();
                for (var index = 0; index < actionButtons.length; index++) {
                    if (actionButtons[index].contains(x, y)) {
                        var action = actions[index];
                        if (!selectedTargets.isEmpty() || action == WideAreaInterference.Action.WIDE_AREA_EMPOWER) {
                            activateAction(action);
                            return true;
                        }
                    }
                }
            }
            if (display.contains(x, y) && WideAreaInterferenceClientState.isRtsView()) {
                if (pickingWorkPoint != null) {
                    var point = raycastBlock(x, y);
                    if (point != null) {
                        if (pickingWorkPoint.equals("input")) workInput = point;
                        else workOutput = point;
                        pickingWorkPoint = null;
                    }
                    return true;
                }
                if (altDown()) {
                    regionFirst = raycastBlock(x, y);
                    regionLast = regionFirst;
                    regionHeight = 1;
                    regionVerticalOffset = 0;
                    beginDrag(DragMode.HIDE, x, y);
                    return true;
                }
                if (editableWorkBox() && (resizeFace = hoveredFace(x, y)) != null) {
                    beforeResize = new RtsWorkBox(workFirst, workLast);
                    resizeRemainder = 0;
                    beginDrag(DragMode.RESIZE, x, y);
                    return true;
                }
                if (armedAction == WideAreaInterference.Action.MOVE) {
                    var point = raycastMoveDestination(x, y);
                    if (point != null) issue(armedAction, point, point, null);
                    armedAction = null;
                    return true;
                }
                if (armedAction == WideAreaInterference.Action.MISIDENTIFICATION) {
                    var target = raycastEntity(x, y);
                    if (target != null) issue(armedAction, BlockPos.ZERO, BlockPos.ZERO, target.getUUID());
                    armedAction = null;
                    return true;
                }
                if (armedAction == WideAreaInterference.Action.GATHER
                        || armedAction == WideAreaInterference.Action.FARM || armedAction == WideAreaInterference.Action.WORK) {
                    var level = Objects.requireNonNull(minecraft).level;
                    if (level == null) return true;
                    regionHeight = 1;
                    regionVerticalOffset = 0;
                    var first = raycastBlock(x, y);
                    if (Objects.requireNonNull(minecraft).level != level) return true;
                    regionFirst = first;
                    if (armedAction == WideAreaInterference.Action.WORK && workMode == WorkSettings.Mode.FARMING
                            && regionFirst != null && !(level.getBlockState(regionFirst).getBlock()
                            instanceof CropBlock)) {
                        regionFirst = regionFirst.above();
                        regionHeight = 2;
                    }
                    regionLast = regionFirst;
                    if (regionFirst != null) beginDrag(DragMode.REGION, x, y);
                    return true;
                }
                additiveSelection = controlDown();
                subtractSelection = additiveSelection && shiftDown();
                regionFirst = regionLast = null;
                beginDrag(DragMode.SELECT, x, y);
                return true;
            }
        } else if (isPanButton(event) && display.contains(x, y) && WideAreaInterferenceClientState.isRtsView()) {
            if (dragMode != DragMode.NONE || armedAction != null || pickingWorkPoint != null) cancelGesture();
            else if (altDown()) WideAreaInterferenceClientState.clearHiddenBlocks();
            else beginDrag(DragMode.PAN, x, y);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private static boolean isPanButton(MouseButtonEvent event) {
        return event.button() == InputConstants.MOUSE_BUTTON_RIGHT || event.button() == InputConstants.MOUSE_BUTTON_MIDDLE;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragMode == DragMode.RESIZE && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragFace(dragX, dragY);
            return true;
        }
        if (dragMode == DragMode.PAN && isPanButton(event)) {
            if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) WideAreaInterferenceClientState.orbit(dragX, dragY);
            else WideAreaInterferenceClientState.panFromMouse(dragX, dragY);
            return true;
        }
        if (dragMode != DragMode.NONE && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragEndX = Mth.clamp(event.x(), display.x, display.right());
            dragEndY = Mth.clamp(event.y(), display.y, display.bottom());
            updateSelectionEnd(dragEndX, dragEndY);
            syncWorldState();
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragMode == DragMode.PAN && isPanButton(event)) {
            dragMode = DragMode.NONE;
            return true;
        }
        if (dragMode != DragMode.NONE && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragEndX = Mth.clamp(event.x(), display.x, display.right());
            dragEndY = Mth.clamp(event.y(), display.y, display.bottom());
            updateSelectionEnd(dragEndX, dragEndY);
            var completed = dragMode;
            if (completed == DragMode.SELECT) completeWorldSelection();
            else if (completed == DragMode.REGION) completeRegionCommand();
            else if (completed == DragMode.HIDE) {
                var box = selectionBounds();
                if (box != null) {
                    WideAreaInterferenceClientState.hideRegion(BlockPos.containing(box.minX, box.minY, box.minZ),
                            BlockPos.containing(box.maxX - 1, box.maxY - 1, box.maxZ - 1));
                }
            }
            dragMode = DragMode.NONE;
            resizeFace = null;
            beforeResize = null;
            regionFirst = regionLast = null;
            syncWorldState();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (workPanelVisible() && workPanel.contains(mouseX, mouseY)) {
            if (workPage == 0) workScroll = Math.clamp(workScroll - (int) Math.signum(scrollY), 0,
                    Math.max(0, WorkSettings.Mode.values().length - Math.max(1, (workPanel.height - scaled(130)) / scaled(23))));
            return true;
        }
        if (roster.contains(mouseX, mouseY)) {
            rosterScroll = Mth.clamp(
                    rosterScroll - (int) Math.signum(scrollY),
                    0,
                    maxRosterScroll(visibleRoster().size()));
            return true;
        }
        if (display.contains(mouseX, mouseY) && WideAreaInterferenceClientState.isRtsView()) {
            if (dragMode == DragMode.SELECT) return true;
            var face = editableWorkBox() ? hoveredFace(mouseX, mouseY) : null;
            var step = (int) Math.signum(scrollY) * (controlDown() ? 4 : 1);
            if (face != null || dragMode == DragMode.RESIZE) {
                resizeWorkBox(resizeFace != null ? resizeFace : Objects.requireNonNull(face), step);
            } else if (dragMode == DragMode.REGION || dragMode == DragMode.HIDE) {
                if (altDown() && dragMode != DragMode.HIDE || shiftDown()) {
                    regionVerticalOffset += step;
                } else {
                    regionHeight = Math.clamp(regionHeight + step, 1, maxRegionHeight());
                }
                clampRegionVerticalOffset();
            } else if (altDown()) {
                WideAreaInterferenceClientState.elevate(scrollY * 2);
            } else {
                WideAreaInterferenceClientState.zoom(-scrollY);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (hasFocusedWorkInput()) return super.keyPressed(event);
        if (event.key() == InputConstants.KEY_ESCAPE) {
            if (armedAction != null || pickingWorkPoint != null || dragMode != DragMode.NONE) {
                cancelGesture();
                return true;
            }
            if (workOpen) { workOpen = false; return true; }
        }
        if (WideAreaInterferenceClientState.isRtsView()) {
            switch (event.key()) {
                case InputConstants.KEY_W, InputConstants.KEY_UP -> movementKeys[0] = true;
                case InputConstants.KEY_S, InputConstants.KEY_DOWN -> movementKeys[1] = true;
                case InputConstants.KEY_A, InputConstants.KEY_LEFT -> movementKeys[2] = true;
                case InputConstants.KEY_D, InputConstants.KEY_RIGHT -> movementKeys[3] = true;
                case InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT -> zoomKeys[0] = true;
                case InputConstants.KEY_SPACE -> zoomKeys[1] = true;
                case InputConstants.KEY_HOME -> {
                    var player = Objects.requireNonNull(minecraft).player;
                    if (player != null) WideAreaInterferenceClientState.focus(player.position());
                }
                case InputConstants.KEY_F -> {
                    var level = Objects.requireNonNull(minecraft).level;
                    if (level == null) return true;
                    selectedTargets.stream().map(this::findEntry).filter(Objects::nonNull)
                            .map(entry -> level.getEntity(entry.entityId())).filter(Objects::nonNull)
                            .filter(entity -> selectedTargets.contains(entity.getUUID()))
                            .findFirst().ifPresent(WideAreaInterferenceClientState::focusTarget);
                }
                case InputConstants.KEY_Q -> turnKeys[0] = true;
                case InputConstants.KEY_E -> turnKeys[1] = true;
                case InputConstants.KEY_1 -> activateAction(WideAreaInterference.Action.MOVE);
                case InputConstants.KEY_2 -> activateAction(WideAreaInterference.Action.MISIDENTIFICATION);
                case InputConstants.KEY_3 -> activateAction(WideAreaInterference.Action.STUPOR);
                case InputConstants.KEY_4 -> activateAction(WideAreaInterference.Action.IMPRESSION);
                case InputConstants.KEY_5 -> activateAction(WideAreaInterference.Action.WORK);
                case InputConstants.KEY_6 -> activateAction(WideAreaInterference.Action.COORDINATED_EMPOWER);
                case InputConstants.KEY_7 -> activateAction(WideAreaInterference.Action.WIDE_AREA_EMPOWER);
                default -> {
                    return super.keyPressed(event);
                }
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        switch (event.key()) {
            case InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT -> zoomKeys[0] = false;
            case InputConstants.KEY_SPACE -> zoomKeys[1] = false;
            case InputConstants.KEY_Q -> turnKeys[0] = false;
            case InputConstants.KEY_E -> turnKeys[1] = false;
            case InputConstants.KEY_W, InputConstants.KEY_UP -> movementKeys[0] = false;
            case InputConstants.KEY_S, InputConstants.KEY_DOWN -> movementKeys[1] = false;
            case InputConstants.KEY_A, InputConstants.KEY_LEFT -> movementKeys[2] = false;
            case InputConstants.KEY_D, InputConstants.KEY_RIGHT -> movementKeys[3] = false;
            default -> {
                return super.keyReleased(event);
            }
        }
        return true;
    }

    private void cancelGesture() {
        if (beforeResize != null) {
            workFirst = beforeResize.first();
            workLast = beforeResize.last();
            fillVertexFields();
            beforeResize = null;
        }
        dragMode = DragMode.NONE;
        resizeFace = null;
        regionFirst = regionLast = null;
        armedAction = null;
        pickingWorkPoint = null;
    }

    private boolean hasFocusedWorkInput() {
        if (workFilter != null && workFilter.isFocused()) return true;
        for (var field : workCoordinates) if (field.isFocused()) return true;
        return false;
    }

    private void activateAction(WideAreaInterference.Action action) {
        if (!WideAreaInterferenceClientState.isRtsView()) return;
        if (action != WideAreaInterference.Action.WIDE_AREA_EMPOWER && selectedTargets.isEmpty()) return;
        if (action == WideAreaInterference.Action.WORK) {
            cancelGesture();
            workOpen = !workOpen;
            workError = "";
            if (workOpen) workQueryTicks = 40;
            return;
        }
        if (action == WideAreaInterference.Action.STUPOR
                || action == WideAreaInterference.Action.IMPRESSION
                || action == WideAreaInterference.Action.COORDINATED_EMPOWER
                || action == WideAreaInterference.Action.WIDE_AREA_EMPOWER) {
            issue(action, BlockPos.ZERO, BlockPos.ZERO, null);
            armedAction = null;
        } else {
            armedAction = armedAction == action ? null : action;
        }
    }

    private void toggleViewMode() {
        SkillSoundClient.playLocal(AddonSkillSounds.WIDE_AREA_INTERFERENCE_GRID);
        cancelGesture();
        releaseCameraKeys();
        workOpen = false;
        dragMode = DragMode.NONE;
        if (workFilter != null) workFilter.setFocused(false);
        if (WideAreaInterferenceClientState.isTargetView()) WideAreaInterferenceClientState.showRts();
        else WideAreaInterferenceClientState.showTargetViews();
    }

    private void toggleViewed(MentaloutRosterClientState.Entry entry) {
        if (!viewedTargets.remove(entry.targetUuid())) {
            if (viewedTargets.size() >= WideAreaInterferenceClientState.MAX_TARGET_VIEWS) {
                var minecraft = Objects.requireNonNull(this.minecraft);
                if (minecraft.player != null) minecraft.player.displayClientMessage(Component.translatable(
                        "message.academy.wide_area_interference.view_limit"), true);
                return;
            }
            viewedTargets.add(entry.targetUuid());
        }
        syncViewedTargets(MentaloutRosterClientState.snapshot().entries());
    }

    private void release(UUID targetUuid) {
        selectedTargets.remove(targetUuid);
        viewedTargets.remove(targetUuid);
        issue(WideAreaInterference.Action.RELEASE, BlockPos.ZERO, BlockPos.ZERO, null, List.of(targetUuid));
    }

    private void completeRegionCommand() {
        var level = Objects.requireNonNull(minecraft).level;
        if (level == null || armedAction == null) return;
        try {
            var bounds = selectionBounds();
            if (bounds == null) return;
            var region = WorkSelection.region(level.dimension().location(), bounds);
            if (armedAction == WideAreaInterference.Action.WORK) {
                workFirst = region.minimum();
                workLast = region.maximum();
                workPage = 1;
                editingVertices = true;
                fillVertexFields();
                workError = "";
            } else issue(armedAction, region.minimum(), region.maximum(), null);
        } catch (IllegalArgumentException exception) {
            workError = "invalid_region";
        }
        armedAction = null;
        regionFirst = regionLast = null;
        regionHeight = 1;
        regionVerticalOffset = 0;
    }

    private boolean editableWorkBox() {
        return workOpen && workPage == 1 && workFirst != null && workLast != null
                && armedAction == null && pickingWorkPoint == null
                && (dragMode == DragMode.NONE || dragMode == DragMode.RESIZE);
    }

    private @Nullable ScreenPoint handlePosition(Direction face, int extra) {
        var first = Objects.requireNonNull(workFirst);
        var last = Objects.requireNonNull(workLast);
        var center = Vec3.atCenterOf(first).add(Vec3.atCenterOf(last)).scale(0.5);
        var corner = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? last : first;
        var axis = face.getAxis();
        var length = Math.abs(axis.choose(corner.getX() + 0.5 - center.x, corner.getY() + 0.5 - center.y,
                corner.getZ() + 0.5 - center.z)) + 0.5;
        var point = center.relative(face, length + extra);
        return project(point);
    }

    private @Nullable Direction hoveredFace(double x, double y) {
        if (!display.contains(x, y) || workPanelVisible() && workPanel.contains(x, y)) return null;
        Direction result = null;
        double distance = Math.max(5, scaled(7));
        for (var face : Direction.values()) {
            var point = handlePosition(face, 0);
            if (point == null) continue;
            var d = Math.hypot(x - point.x, y - point.y);
            if (d < distance) {
                result = face;
                distance = d;
            }
        }
        return result;
    }

    private void renderHandles(ProgramUiGraphics graphics, int mouseX, int mouseY) {
        var hovered = resizeFace != null ? resizeFace : hoveredFace(mouseX, mouseY);
        for (var face : Direction.values()) {
            var point = handlePosition(face, 0);
            if (point == null || !display.contains(point.x, point.y)
                    || workPanelVisible() && workPanel.contains(point.x, point.y)) continue;
            int x = (int) Math.round(point.x), y = (int) Math.round(point.y);
            int r = Math.max(2, scaled(3));
            graphics.fill(x - r - 1, y - r - 1, x + r + 1, y + r + 1, PANEL);
            graphics.fill(x - r, y - r, x + r, y + r, face == hovered ? SELECTION : PRIMARY);
        }
    }

    private void dragFace(double dx, double dy) {
        var face = Objects.requireNonNull(resizeFace);
        var start = handlePosition(face, 0);
        var end = handlePosition(face, 1);
        if (start == null || end == null) return;
        double x = end.x - start.x, y = end.y - start.y;
        var pixels = Math.hypot(x, y);
        resizeRemainder += pixels < 1 ? -dy / 8 : (dx * x + dy * y) / (pixels * Math.max(3, pixels));
        int step = (int) resizeRemainder;
        if (step == 0) return;
        resizeRemainder -= step;
        resizeWorkBox(face, step);
    }

    private void resizeWorkBox(Direction face, int step) {
        var level = Objects.requireNonNull(minecraft).level;
        if (level == null) return;
        var box = new RtsWorkBox(Objects.requireNonNull(workFirst), Objects.requireNonNull(workLast));
        var next = box.resize(face, step, level.getMinBuildHeight(), level.getMaxBuildHeight());
        workFirst = next.first();
        workLast = next.last();
        workError = "";
        fillVertexFields();
        syncWorldState();
    }

    private void issue(
            WideAreaInterference.Action action,
            BlockPos first,
            BlockPos second,
            @Nullable UUID entityTarget
    ) {
        issue(action, first, second, entityTarget, List.copyOf(selectedTargets));
    }

    private void issue(
            WideAreaInterference.Action action,
            BlockPos first,
            BlockPos second,
            @Nullable UUID entityTarget,
            List<UUID> targets
    ) {
        issue(action, first, second, entityTarget, targets, "");
    }

    private void issue(WideAreaInterference.Action action, BlockPos first, BlockPos second,
                       @Nullable UUID entityTarget, List<UUID> targets, String workData) {

        if (action == WideAreaInterference.Action.QUERY_WORK && !targets.isEmpty()) targets = targets.subList(0, 1);
        for (int start = 0; start < targets.size(); start += WideAreaInterference.MAX_TARGETS) {
            var batch = targets.subList(start, Math.min(start + WideAreaInterference.MAX_TARGETS, targets.size()));
            MisakaNetworkClient.send(new WideAreaInterference.CommandPacket(
                    MentaloutRequestGuard.nextClientSequence(), action, batch, first, second, entityTarget, workData));
        }
    }

    private boolean isClick() {
        return Math.hypot(dragEndX - dragStartX, dragEndY - dragStartY) < Math.max(3, scaled(4));
    }

    private List<LivingEntity> marqueeEntities() {
        var drag = normalizedDrag();
        var hits = new ArrayList<LivingEntity>();
        for (var entity : visibleEntities()) {
            var center = project(entity);
            if (center != null && drag.contains(center.x, center.y)
                    && !(workPanelVisible() && workPanel.contains(center.x, center.y))) hits.add(entity);
        }
        return hits;
    }

    private void completeWorldSelection() {
        var click = isClick();
        List<LivingEntity> hits;
        if (click) {
            var entity = raycastEntity(dragEndX, dragEndY);
            hits = entity == null ? List.of() : List.of(entity);
        } else {
            hits = marqueeEntities();
        }
        if (!additiveSelection) {
            selectedTargets.clear();
            pendingSelection.clear();
        }
        var enroll = new ArrayList<UUID>();
        for (var entity : hits) {
            var id = entity.getUUID();
            if (subtractSelection || click && additiveSelection
                    && (selectedTargets.contains(id) || pendingSelection.contains(id))) {
                selectedTargets.remove(id);
                pendingSelection.remove(id);
            } else if (MentaloutRosterClientState.isControlledTarget(id)) {
                selectedTargets.add(id);
            } else if (pendingSelection.add(id)) {
                enroll.add(id);
            }
        }
        if (!enroll.isEmpty()) enrollmentTimeout = 100;
        for (int start = 0; start < enroll.size(); start += WideAreaInterference.MAX_TARGETS) {
            var batch = enroll.subList(start, Math.min(start + WideAreaInterference.MAX_TARGETS, enroll.size()));
            MisakaNetworkClient.send(new WideAreaInterference.EnrollPacket(
                    MentaloutRequestGuard.nextClientSequence(), batch));
        }
    }

    private @Nullable LivingEntity raycastEntity(double mouseX, double mouseY) {
        if (Objects.requireNonNull(minecraft).level == null) return null;
        LivingEntity best = null;
        var bestDistance = Double.MAX_VALUE;
        for (var entity : visibleEntities()) {
            var center = project(entity);
            if (center == null) continue;
            var distance = Math.hypot(mouseX - center.x, mouseY - center.y);
            var bounds = projectBounds(entity.getBoundingBox().inflate(0.20));
            if (distance > Math.max(3, scaled(4)) && (bounds == null || !bounds.contains(mouseX, mouseY))) continue;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entity;
            }
        }
        return best;
    }

    private @Nullable BlockPos raycastBlock(double mouseX, double mouseY) {
        var hit = raycastBlockHit(mouseX, mouseY);
        return hit == null ? null : hit.getBlockPos().immutable();
    }

    private @Nullable BlockPos raycastMoveDestination(double mouseX, double mouseY) {
        var hit = raycastBlockHit(mouseX, mouseY);
        return hit == null ? null : hit.getBlockPos().relative(hit.getDirection()).immutable();
    }

    private @Nullable BlockHitResult raycastBlockHit(double mouseX, double mouseY) {
        var minecraft = Objects.requireNonNull(this.minecraft);
        if (minecraft.level == null || minecraft.player == null) return null;
        var camera = minecraft.gameRenderer.getMainCamera();
        var origin = camera.getPosition();
        var direction = rayDirection(mouseX, mouseY);
        var hit = minecraft.level.clip(new ClipContext(
                origin,
                origin.add(direction.scale(WideAreaInterferenceClientState.pickDistance())),
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,
                minecraft.player) {
            @Override
            public VoxelShape getBlockShape(BlockState state, BlockGetter level, BlockPos pos) {
                return WideAreaInterferenceClientState.isBlockHidden(pos)
                        ? Shapes.empty() : super.getBlockShape(state, level, pos);
            }
        });
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    private Vec3 rayDirection(double mouseX, double mouseY) {
        var renderedDirection = WideAreaInterferenceClientState.rayDirection(mouseX, mouseY, width, height);
        if (renderedDirection != null) return renderedDirection;
        var minecraft = Objects.requireNonNull(this.minecraft);
        var camera = minecraft.gameRenderer.getMainCamera();
        var forward = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        var right = forward.cross(new Vec3(0.0, 1.0, 0.0)).normalize();
        var up = right.cross(forward).normalize();
        var nx = (mouseX - width / 2.0) / (width / 2.0);
        var ny = (mouseY - height / 2.0) / (height / 2.0);
        var tangent = Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2.0);
        var aspect = (double) width / height;
        return forward.add(right.scale(nx * tangent * aspect))
                .subtract(up.scale(ny * tangent)).normalize();
    }

    private List<LivingEntity> visibleEntities() {
        var minecraft = Objects.requireNonNull(this.minecraft);
        if (minecraft.level == null || minecraft.player == null) return List.of();
        var player = minecraft.player;
        var range = WideAreaInterference.MAX_COMMAND_RANGE;
        return minecraft.level.getEntitiesOfClass(
                LivingEntity.class,
                player.getBoundingBox().inflate(range),
                entity -> entity != player && entity.isAlive() && !entity.isRemoved()
                        && player.distanceToSqr(entity) <= range * range);
    }

    private @Nullable ScreenPoint project(LivingEntity entity) {
        return project(entity.getBoundingBox().getCenter());
    }

    private @Nullable ScreenPoint project(Vec3 point) {
        var rendered = WideAreaInterferenceClientState.projectWorld(point, width, height);
        if (rendered != null) return new ScreenPoint(rendered.x(), rendered.y());
        var minecraft = Objects.requireNonNull(this.minecraft);
        var camera = minecraft.gameRenderer.getMainCamera();
        var forward = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        var right = forward.cross(new Vec3(0.0, 1.0, 0.0)).normalize();
        var up = right.cross(forward).normalize();
        var delta = point.subtract(camera.getPosition());
        var depth = delta.dot(forward);
        if (depth <= 0.1) return null;
        var tangent = Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2.0);
        var aspect = (double) width / height;
        var nx = delta.dot(right) / (depth * tangent * aspect);
        var ny = delta.dot(up) / (depth * tangent);
        return new ScreenPoint((nx + 1.0) * width / 2.0, (1.0 - ny) * height / 2.0);
    }

    private @Nullable ProjectedBounds projectBounds(AABB box) {
        var minX = Double.POSITIVE_INFINITY;
        var minY = Double.POSITIVE_INFINITY;
        var maxX = Double.NEGATIVE_INFINITY;
        var maxY = Double.NEGATIVE_INFINITY;
        var projected = false;
        for (var x : new double[]{box.minX, box.maxX}) {
            for (var y : new double[]{box.minY, box.maxY}) {
                for (var z : new double[]{box.minZ, box.maxZ}) {
                    var point = project(new Vec3(x, y, z));
                    if (point == null) continue;
                    projected = true;
                    minX = Math.min(minX, point.x);
                    minY = Math.min(minY, point.y);
                    maxX = Math.max(maxX, point.x);
                    maxY = Math.max(maxY, point.y);
                }
            }
        }
        return projected ? new ProjectedBounds(minX, minY, maxX, maxY) : null;
    }

    private void beginDrag(DragMode mode, double x, double y) {
        dragMode = mode;
        if (regionFirst != null && (mode == DragMode.REGION || mode == DragMode.HIDE)) {
            var hit = raycastBlockHit(x, y);
            selectionPlaneY = hit == null ? regionFirst.getY() + 1.0 : hit.getLocation().y;
        }
        dragStartX = dragEndX = x;
        dragStartY = dragEndY = y;
    }

    private int[] regionDimensions() {
        if (regionFirst == null || regionLast == null) return new int[]{1, regionHeight, 1};
        return new int[]{
                Math.abs(regionFirst.getX() - regionLast.getX()) + 1,
                regionHeight,
                Math.abs(regionFirst.getZ() - regionLast.getZ()) + 1
        };
    }

    private void clampRegionVerticalOffset() {
        var minecraft = Objects.requireNonNull(this.minecraft);
        if (minecraft.level == null || regionFirst == null || regionLast == null) return;
        var baseTopY = Math.min(regionFirst.getY(), regionLast.getY());
        var minimumOffset = minecraft.level.getMinBuildHeight() + regionHeight - 1 - baseTopY;
        var maximumOffset = minecraft.level.getMaxBuildHeight() - 1 - baseTopY;
        regionVerticalOffset = Math.clamp(regionVerticalOffset, minimumOffset, maximumOffset);
    }

    private Rect normalizedDrag() {
        var x = (int) Math.floor(Math.min(dragStartX, dragEndX));
        var y = (int) Math.floor(Math.min(dragStartY, dragEndY));
        var right = (int) Math.ceil(Math.max(dragStartX, dragEndX));
        var bottom = (int) Math.ceil(Math.max(dragStartY, dragEndY));
        return new Rect(x, y, Math.max(1, right - x), Math.max(1, bottom - y));
    }

    private int rosterVisibleRows() {
        var listTop = rosterListTop();
        var listBottom = roster.bottom() - rosterFooterHeight;
        return Math.max(0, (listBottom - listTop) / Math.max(1, rowHeight));
    }

    private int maxRosterScroll(int entryCount) {
        return Math.max(0, entryCount - Math.max(1, rosterVisibleRows()));
    }

    private int rosterVisualRowAt(List<MentaloutRosterClientState.Entry> entries, double mouseX, double mouseY) {
        var listTop = rosterListTop();
        var listBottom = roster.bottom() - rosterFooterHeight;
        if (mouseY < listTop || mouseY >= listBottom) return -1;
        var visible = rosterVisibleRows();
        rosterScroll = Mth.clamp(rosterScroll, 0, maxRosterScroll(entries.size()));
        for (var visual = 0; visual < visible && rosterScroll + visual < entries.size(); visual++) {
            if (rowBounds(visual).contains(mouseX, mouseY)) return visual;
        }
        return -1;
    }

    private Rect rowBounds(int visualRow) {
        var rowInset = scaled(2.0f);
        return new Rect(
                roster.x + rowInset,
                rosterListTop() + visualRow * rowHeight,
                roster.width - rowInset * 2,
                rowHeight - 1
        );
    }

    private Rect removeButton(Rect row) {
        var inset = scaled(2.0f);
        var width = scaled(14.0f);
        return new Rect(row.right() - inset - width, row.y + inset,
                width, Math.max(1, row.height - inset * 2));
    }

    private Rect eyeButton(Rect row) {
        var inset = scaled(2.0f);
        var width = scaled(15.0f);
        var remove = removeButton(row);
        return new Rect(remove.x - scaled(2.0f) - width, row.y + inset,
                width, Math.max(1, row.height - inset * 2));
    }

    private void toggleSelection(UUID id) {
        if (!selectedTargets.remove(id)) selectedTargets.add(id);
    }

    private MentaloutRosterClientState.@Nullable Entry findEntry(UUID id) {
        return MentaloutRosterClientState.snapshot().entries().stream()
                .filter(entry -> entry.targetUuid().equals(id)).findFirst().orElse(null);
    }

    private boolean shiftDown() {
        var minecraft = Objects.requireNonNull(this.minecraft);
        return InputConstants.isKeyDown(minecraft.getWindow().getWindow(), InputConstants.KEY_LSHIFT)
                || InputConstants.isKeyDown(minecraft.getWindow().getWindow(), InputConstants.KEY_RSHIFT);
    }

    private boolean controlDown() {
        var minecraft = Objects.requireNonNull(this.minecraft);
        return InputConstants.isKeyDown(minecraft.getWindow().getWindow(), InputConstants.KEY_LCONTROL)
                || InputConstants.isKeyDown(minecraft.getWindow().getWindow(), InputConstants.KEY_RCONTROL);
    }

    private boolean altDown() {
        var minecraft = Objects.requireNonNull(this.minecraft);
        return InputConstants.isKeyDown(minecraft.getWindow().getWindow(), InputConstants.KEY_LALT)
                || InputConstants.isKeyDown(minecraft.getWindow().getWindow(), InputConstants.KEY_RALT);
    }

    private static WideAreaInterference.Action[] operationActions() {
        return new WideAreaInterference.Action[]{
                WideAreaInterference.Action.MOVE,
                WideAreaInterference.Action.MISIDENTIFICATION,
                WideAreaInterference.Action.STUPOR,
                WideAreaInterference.Action.IMPRESSION,
                WideAreaInterference.Action.WORK,
                WideAreaInterference.Action.COORDINATED_EMPOWER,
                WideAreaInterference.Action.WIDE_AREA_EMPOWER
        };
    }

    private static void border(ProgramUiGraphics graphics, Rect rect, int color) {
        SkillChromeDraw.strokeRectExact(graphics, rect.x, rect.y, rect.width, rect.height, color);
    }

    private void button(
            ProgramUiGraphics graphics,
            Rect bounds,
            Component label,
            int mouseX,
            int mouseY,
            boolean enabled,
            boolean selected
    ) {
        var hover = enabled && bounds.contains(mouseX, mouseY);
        SkillChromeDraw.drawPlaneControl(graphics, bounds.x, bounds.y, bounds.width, bounds.height,
                enabled, selected, hover, false, SELECTION);
        var labelText = label.getString();
        if (bounds.contains(mouseX, mouseY) && roster.contains(mouseX, mouseY)) hoverText = labelText;
        var labelWidth = Math.max(1, bounds.width - (bounds.x < roster.right() ? 2 : scaled(6.0f)));
        var fontSize = fitFontSize(labelText, bodyFontSize, labelWidth);
        centeredText(graphics,
                labelText,
                bounds.x + bounds.width / 2.0f,
                bounds.y + centeredTextY(bounds.height, fontSize),
                enabled ? (selected || hover ? PRIMARY : SECONDARY) : DISABLED,
                fontSize,
                labelWidth);
    }

    private void iconButton(
            ProgramUiGraphics graphics,
            Rect bounds,
            String glyph,
            int mouseX,
            int mouseY,
            boolean selected
    ) {
        var hover = bounds.contains(mouseX, mouseY);
        SkillChromeDraw.drawPlaneControl(graphics, bounds.x, bounds.y, bounds.width, bounds.height,
                true, selected, hover, false, SELECTION);
        var fontSize = Math.max(SkillGuiTokens.FONT_MIN_READABLE, Math.min(bodyFontSize, bounds.height * 0.62f));
        centeredText(graphics,
                glyph,
                bounds.x + bounds.width / 2.0f,
                bounds.y + centeredTextY(bounds.height, fontSize),
                selected || hover ? PRIMARY : SECONDARY,
                fontSize,
                bounds.width - 2);
    }

    private void text(
            ProgramUiGraphics graphics,
            String value,
            float x,
            float y,
            int color,
            float fontSize,
            float maximumWidth
    ) {
        graphics.text(value, x, y, color, fontSize, maximumWidth);
    }

    private void centeredText(
            ProgramUiGraphics graphics,
            String value,
            float centerX,
            float y,
            int color,
            float fontSize,
            float maximumWidth
    ) {
        graphics.centeredText(value, centerX, y, color, fontSize, maximumWidth);
    }

    private void wrappedText(
            ProgramUiGraphics graphics,
            String value,
            int x,
            int y,
            float fontSize,
            int maximumWidth,
            int lineHeight
    ) {
        var lines = ProgramUiGraphics.wrap(value, maximumWidth, fontSize);
        var count = Math.min(3, lines.size());
        for (var index = 0; index < count; index++) {
            var line = lines.get(index);
            if (index == count - 1 && lines.size() > count) {
                line = ProgramUiGraphics.fit(line + "…", maximumWidth, fontSize);
            }
            text(graphics, line, x, y + index * lineHeight, SECONDARY, fontSize, maximumWidth);
        }
    }

    private float fitFontSize(@Nullable String value, float preferred, float maximumWidth) {
        if (value == null || value.isEmpty() || maximumWidth <= 0.0f) return preferred;
        var width = TextWidget.Companion.getTextWidth(value, preferred);
        if (width <= maximumWidth) return preferred;
        return Math.max(SkillGuiTokens.FONT_MIN_READABLE, preferred * maximumWidth / width);
    }

    private int centeredTextY(int height, float fontSize) {
        var textHeight = TextWidget.Companion.getTextHeight("Ag", fontSize);
        return Math.max(0, Math.round((height - textHeight) / 2.0f));
    }

    @Override
    public void removed() {
        SkillSoundClient.playLocal(AddonSkillSounds.WIDE_AREA_INTERFERENCE_CLOSE);
        WorkOrderClientState.clear();
        WideAreaInterferenceClientState.close();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private enum DragMode {
        NONE,
        SELECT,
        RESIZE,
        REGION,
        HIDE,
        PAN
    }

    private record Rect(int x, int y, int width, int height) {
        private int right() {
            return x + width;
        }

        private int bottom() {
            return y + height;
        }

        private boolean contains(double pointX, double pointY) {
            return pointX >= x && pointX < right() && pointY >= y && pointY < bottom();
        }
    }

    private record ScreenPoint(double x, double y) {
    }

    private record TargetTile(UUID targetId, Rect bounds) {
    }

    private record ProjectedBounds(double minX, double minY, double maxX, double maxY) {
        private boolean contains(double x, double y) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY;
        }
    }
}
