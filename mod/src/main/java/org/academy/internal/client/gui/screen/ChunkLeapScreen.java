package org.academy.internal.client.gui.screen;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import org.academy.api.client.input.KeyEvent;
import org.academy.api.client.gui.event.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.academy.api.client.gui.chrome.SkillChromeDraw;
import org.academy.api.client.gui.chrome.SkillGuiTokens;
import org.academy.api.client.gui.chrome.SkillTypography;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.resources.sounds.SkillSoundClient;
import org.academy.api.client.util.ClientUtil;
import org.academy.internal.client.ability.teleport.*;
import org.academy.internal.client.gui.AcademyGuiFont;
import org.academy.internal.client.gui.OperationGuideOverlay;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapCost;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapSelection;
import org.academy.internal.common.ability.teleport.map.ChunkMapClientState;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.gui.map.ChunkMapRenderer;
import org.academy.internal.gui.map.ChunkMapSelection;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

import java.util.*;

public final class ChunkLeapScreen extends UiScreen {
    private static final int BORDER_DIM = SkillGuiTokens.DIVIDER_INNER;
    private static final int INSET = SkillGuiTokens.SURFACE_ROW;
    private static final int TEXT = SkillGuiTokens.TEXT_PRIMARY;
    private static final int DIM = SkillGuiTokens.TEXT_SECONDARY;
    private static final int MUTED = SkillGuiTokens.TEXT_MUTED;
    private static final int ACCENT = SkillGuiTokens.ACCENT_TELEPORT;
    private static final int GOOD = SkillGuiTokens.SEMANTIC_OK;
    private static final int DANGER = SkillGuiTokens.SEMANTIC_DANGER;
    private static final int FOOTER_H = SkillGuiTokens.FOOTER_HEIGHT;
    private static final int CONTROL_H = 16;
    private static final double DRAG_THRESHOLD_SQUARED = 9.0;
    private static final double ZOOM_IN_FACTOR = 8.0;
    private static final int ANCHOR_MARGIN_CHUNKS = 16;

    private enum Page {
        BLOCKS,
        ENTITIES
    }

    private final Font mapFont = AcademyGuiFont.get();
    private final ChunkMapSelection selection = new ChunkMapSelection();
    private final ChunkMapViewClient viewClient = new ChunkMapViewClient();
    private final Map<String, double[]> centerByDimension = new HashMap<>();
    private @Nullable ChunkMapTexture mapTexture;
    private @Nullable ChunkMapRenderer renderer;
    private List<ResourceKey<Level>> dimensions = new ArrayList<>();
    private int dimensionIndex;
    private ResourceKey<Level> dimension = ChunkMapViewClient.playerDimension();

    private Page page = Page.BLOCKS;
    private boolean placingTarget;
    private int panButton = -1;
    private double panChunkX;
    private double panChunkZ;
    private double zoom = 1.0;
    private @Nullable BlockGesture blockGesture;
    private Component statusMessage = Component.empty();
    private int statusColor = MUTED;
    private @Nullable UUID pendingOpId;
    private @Nullable UUID pendingTeleportId;
    private @Nullable Confirmation confirmation;
    private long confirmationUntil;
    private long teleportDeadline;

    private record Confirmation(Page page, ChunkMapSelection.@Nullable Source source,
                                ChunkMapSelection.@Nullable Anchor anchor, boolean movePlayers,
                                ChunkMapSelection.@Nullable EntityDraft entity, boolean alignDirection) {
    }
    private final OperationGuideOverlay operationGuide = new OperationGuideOverlay();

    private final Map<String, Rect> buttonRects = new HashMap<>();
    private @Nullable Rect executeRect;
    private @Nullable Workspace workspace;

    private @Nullable EditBox coordinateXBox;
    private @Nullable EditBox coordinateZBox;
    private boolean coordinateBoxesVisible;
    private long inspectedChunk = Long.MIN_VALUE;
    private long lastInspectRequestMs;
    private long hoveredChunk = Long.MIN_VALUE;
    private double lastMouseX = Double.NaN;
    private double lastMouseY = Double.NaN;
    private final ChunkMapClientState.Listener dataListener = this::onDataChanged;

    public ChunkLeapScreen() {
        super(Component.translatable("skill.academy.chunk_leap"));
    }

    @Override
    protected void onInit() {
        font = mapFont;
        workspace = createWorkspace();
        buttonRects.clear();
        executeRect = null;
        coordinateBoxesVisible = false;
        operationGuide.reset();

        coordinateXBox = createCoordinateBox("chunk_leap.coord.x_hint");
        coordinateZBox = createCoordinateBox("chunk_leap.coord.z_hint");

        dimensions = discoverDimensions();
        dimensionIndex = Math.max(0, dimensions.indexOf(dimension));
        if (dimensions.isEmpty()) dimensions = List.of(dimension);

        if (mapTexture == null) {
            mapTexture = new ChunkMapTexture(0, 0);
            renderer = new ChunkMapRenderer(mapTexture);
        }
        zoom = minZoom();
        viewClient.newEpoch();
        ChunkMapClientState.addListener(dataListener);
        ChunkMapClientState.beginView(dimension, viewClient.epoch());
        jumpToPlayer(false);
    }

    @Override
    public void removed() {
        super.removed();
        if (ChunkLeapGodView.isActive() || ChunkLeapGodViewClient.isReady()) {
            ChunkLeapGodViewClient.reset();
            MisakaNetworkClient.send(new ChunkLeapPackets.GodViewRequestPacket(
                    dimension.location().toString(), 0, 0, false));
        }
        ChunkMapClientState.removeListener(dataListener);
        viewClient.release(dimension);
        if (renderer != null) {
            renderer.close();
            renderer = null;
        }
        if (mapTexture != null) {
            mapTexture.close();
            mapTexture = null;
        }
    }

    private List<ResourceKey<Level>> discoverDimensions() {
        var minecraft = Objects.requireNonNull(this.minecraft);
        var connection = minecraft.getConnection();
        var result = new ArrayList<ResourceKey<Level>>();
        if (connection != null && connection.levels() != null) {
            result.addAll(connection.levels());
        }
        if (result.isEmpty() && minecraft.level != null) {
            result.add(minecraft.level.dimension());
        }
        result.sort(Comparator.comparing(dimension -> dimension.location().toString()));
        return result;
    }

    private void onDataChanged() {
        for (var result : ChunkMapClientState.drainSwapResults()) {
            if (!result.opId().equals(pendingOpId)) continue;
            if (result.success()) {
                flash("chunk_leap.status.swapped", GOOD);
                viewClient.invalidate();
                Objects.requireNonNull(renderer).resyncAll(dimension);
            } else {
                flash(result.reasonKey(), DANGER);
            }
            pendingOpId = null;
        }
        for (var result : ChunkMapClientState.drainTeleportResults()) {
            if (result.opId() != null) {
                if (!result.opId().equals(pendingTeleportId)) continue;
                pendingTeleportId = null;
            }
            flash(result.success() ? "chunk_leap.status.teleported" : result.reasonKey(),
                    result.success() ? GOOD : DANGER);
        }
    }

    private void submitCoordinates() {
        try {
            var x = coordinateValue(coordinateXBox == null ? null : coordinateXBox.getValue());
            var z = coordinateValue(coordinateZBox == null ? null : coordinateZBox.getValue());
            panChunkX = x >> 4;
            panChunkZ = z >> 4;
            zoom = minZoom();
            syncAnchor();
            flash("chunk_leap.status.moved", MUTED);
            clearCoordinateFocus();
        } catch (RuntimeException bad) {
            flash("chunk_leap.coord.invalid", DANGER);
        }
    }

    static int coordinateValue(@Nullable String value) {
        if (value == null || value.isBlank()) return 0;
        return Integer.parseInt(value.strip());
    }

    private EditBox createCoordinateBox(String hintKey) {
        var box = new EditBox(mapFont, 0, 0, 1, 11, Component.translatable(hintKey));
        box.setHint(Component.literal("0"));
        box.visible = false;
        box.setMaxLength(12);
        box.setBordered(false);
        box.setTextColor(TEXT);
        addRenderableWidget(box);
        return box;
    }

    private void jumpToPlayer(boolean ownDimensionOnly) {
        var player = Objects.requireNonNull(minecraft).player;
        if (ownDimensionOnly && player != null
                && !player.level().dimension().equals(dimension)) {
            switchDimension(player.level().dimension());
            return;
        }
        if (player != null && player.level().dimension().equals(dimension)) {
            panChunkX = player.chunkPosition().x;
            panChunkZ = player.chunkPosition().z;
        } else {
            var remembered = centerByDimension.get(dimension.location().toString());
            if (remembered != null) {
                panChunkX = remembered[0];
                panChunkZ = remembered[1];
            } else {
                panChunkX = 0;
                panChunkZ = 0;
            }
        }
        viewClient.invalidate();
        ensureAnchorCoversView();
    }

    private void switchDimension(@Nullable ResourceKey<Level> next) {
        if (next == null || next.equals(dimension)) return;
        cancelMapGesture();
        centerByDimension.put(dimension.location().toString(), new double[]{panChunkX, panChunkZ});
        dimension = next;
        dimensionIndex = dimensions.indexOf(next);
        viewClient.newEpoch();
        ChunkMapClientState.beginView(dimension, viewClient.epoch());
        jumpToPlayer(false);
        syncAnchor();
        flash("chunk_leap.status.dimension", MUTED);
    }

    private void cycleDimension(int direction) {
        if (dimensions.isEmpty()) return;
        var next = (dimensionIndex + direction + dimensions.size()) % dimensions.size();
        switchDimension(dimensions.get(next));
    }

    private void syncAnchor() {
        if (mapTexture == null) return;
        var minX = (int) (panChunkX - ChunkMapTexture.WINDOW_CHUNKS / 2.0);
        var minZ = (int) (panChunkZ - ChunkMapTexture.WINDOW_CHUNKS / 2.0);
        mapTexture.reanchor(minX, minZ);
        Objects.requireNonNull(renderer).resyncAll(dimension);
        viewClient.invalidate();
    }

    private record Rect(int x, int y, int width, int height) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        boolean contains(double mouseX, double mouseY) {
            return inside(mouseX, mouseY, x, y, width, height);
        }
    }

    private record Workspace(Rect frame, Rect titleBounds, Rect tabs, Rect dimensionPicker, int titleY, int headerBottom,
                             Rect tools, Rect map, Rect summary, Rect footer) {
    }

    private Workspace workspace() {
        return Objects.requireNonNull(workspace);
    }

    private Workspace createWorkspace() {
        var inset = Math.clamp(Math.min(width, height) / 32, 4, 14);
        var frame = new Rect(inset, inset, width - 2 * inset, height - 2 * inset);
        var pad = height < 200 ? 4 : 6;
        var guideWidth = (width >= 350 ? mapFont.width(Component.translatable("screen.academy.operation_guide"))
                : mapFont.width("?")) + 16;
        var titleLeft = frame.x() + 12;
        var titleRight = titleLeft + mapFont.width(title) + 8;
        var tabsWidth = Math.max(mapFont.width(Component.translatable("chunk_leap.page.blocks")),
                mapFont.width(Component.translatable("chunk_leap.page.entities"))) * 2 + 16;
        var tabsLeft = (width - tabsWidth) / 2;
        var pickerRight = frame.right() - guideWidth - 2;
        var pickerWidth = Math.clamp(frame.width() / 4, 92, 142);
        var pickerMinLeft = tabsLeft + tabsWidth + 4;
        var compactHeader = tabsLeft < titleRight || pickerRight - pickerMinLeft < 78;
        var titleY = SkillTypography.centerY(frame.y() + 5, CONTROL_H, mapFont);
        var tabs = new Rect(tabsLeft, frame.y() + (compactHeader ? 22 : 5), tabsWidth, CONTROL_H);
        var compactPickerFloor = Math.clamp(pickerRight - pickerWidth, Math.min(titleRight, titleLeft + 44), titleRight);
        var pickerLeft = Math.max(compactHeader ? compactPickerFloor : pickerMinLeft, pickerRight - pickerWidth);
        var picker = new Rect(pickerLeft, frame.y() + 5, Math.max(0, pickerRight - pickerLeft), CONTROL_H);
        var titleLimitRight = compactHeader ? Math.min(picker.x(), pickerRight) - 6 : tabs.x() - 6;
        var titleBounds = new Rect(titleLeft, frame.y() + 5, Math.max(0, titleLimitRight - titleLeft), CONTROL_H);
        var headerBottom = frame.y() + (compactHeader ? 41 : 26);
        var footer = new Rect(frame.x(), frame.bottom() - FOOTER_H, frame.width(), FOOTER_H);
        var preferredSideWidth = frame.width() * 31 / 100;
        var sideWidth = Math.min(frame.width() - 92, Math.clamp(preferredSideWidth, 139, 300));
        var divider = frame.right() - sideWidth;
        var tools = new Rect(frame.x() + pad, headerBottom + 1, divider - frame.x() - 2 * pad, 22);
        var map = new Rect(tools.x(), tools.bottom(), tools.width(), Math.max(1, footer.y() - pad - tools.bottom()));
        var summary = new Rect(divider + pad, headerBottom + pad + 2, sideWidth - 2 * pad,
                Math.max(0, footer.y() - headerBottom - 2 * pad - 2));
        return new Workspace(frame, titleBounds, tabs, picker, titleY, headerBottom, tools, map, summary, footer);
    }

    private static int loadableChunksPerAxis() {
        int diameter = ChunkLeapClientConfig.viewRadiusChunks() * 2;
        return Math.clamp(diameter, 4, ChunkMapViewClient.MAX_REQUEST_SIDE);
    }

    private double minZoom() {
        var map = workspace().map();
        var largestSide = Math.max(map.width(), map.height());
        var usable = Math.max(4, loadableChunksPerAxis() - 2) * 16.0;
        return Math.max(0.05, largestSide / usable);
    }

    private double maxZoom() {
        return minZoom() * ZOOM_IN_FACTOR;
    }

    private double clampZoom(double value) {
        return Math.clamp(value, minZoom(), maxZoom());
    }

    private int blockXAt(double mouseX) {
        var g = geometry();
        return (int) Math.floor(g.centerChunkX() * 16.0
                + (mouseX - g.left() - g.width() / 2.0) * 16.0 / g.chunkSize());
    }

    private int blockZAt(double mouseY) {
        var g = geometry();
        return (int) Math.floor(g.centerChunkZ() * 16.0
                + (mouseY - g.top() - g.height() / 2.0) * 16.0 / g.chunkSize());
    }
    private ChunkMapRenderer.Geometry geometry() {
        var map = workspace().map();
        return new ChunkMapRenderer.Geometry(map.x(), map.y(), map.width(), map.height(), panChunkX, panChunkZ, zoom);
    }

    private ChunkPos chunkAt(double mouseX, double mouseY) {
        var g = geometry();
        var chunkX = (int) Math.floor(g.centerChunkX() + (mouseX - g.left() - g.width() / 2.0) / g.chunkSize());
        var chunkZ = (int) Math.floor(g.centerChunkZ() + (mouseY - g.top() - g.height() / 2.0) / g.chunkSize());
        return new ChunkPos(chunkX, chunkZ);
    }

    private ChunkLeapRegion visibleRegion() {
        var g = geometry();
        var halfWidth = (int) Math.ceil(g.width() / 2.0 / g.chunkSize());
        var halfHeight = (int) Math.ceil(g.height() / 2.0 / g.chunkSize());
        var minX = (int) Math.floor(panChunkX) - halfWidth;
        var minZ = (int) Math.floor(panChunkZ) - halfHeight;
        return ChunkLeapRegion.ofChunks(dimension, minX, minZ, halfWidth * 2, halfHeight * 2);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (pendingTeleportId != null && Util.getMillis() >= teleportDeadline) {
            pendingTeleportId = null;
            flash("chunk_leap.status.teleport_timeout", DANGER);
        }
        if (ChunkLeapGodView.isActive()) {
            operationGuide.reset();
            renderGodViewOverlay(graphics);
            return;
        }
        renderBackground(graphics, mouseX, mouseY, partialTick);
        zoom = clampZoom(zoom);
        viewClient.tick(dimension, visibleRegion(), ChunkLeapClientConfig.active().isAutoLoadMap());
        if (mapTexture != null) {
            Objects.requireNonNull(renderer).applyTilePatches(dimension);
            mapTexture.upload();
        }
        var g = geometry();

        buttonRects.clear();
        renderHeader(graphics, mouseX, mouseY);
        renderMapTools(graphics, mouseX, mouseY);
        if (renderer != null) {
            renderer.renderMap(graphics, g);
            graphics.fill(g.left(), g.top(), g.right(), g.bottom(), 0x26000000);
            renderer.renderGrid(graphics, g);
            if (page == Page.BLOCKS) renderBlockSelection(renderer, graphics, g, mouseX, mouseY);
            if (ChunkLeapClientConfig.showEntities() || page == Page.ENTITIES) {
                var hovered = hoveredEntityId(mouseX, mouseY);
                var player = Objects.requireNonNull(minecraft).player;
                renderer.renderMarkers(graphics, g, dimension, page == Page.ENTITIES ? selectedEntityId() : -1, hovered,
                        player == null ? null : player.getUUID());
            }
        }
        updateHoverInspection(g, mouseX, mouseY);
        renderCompass(graphics, g);
        border(graphics, g.left(), g.top(), g.width(), g.height());

        renderSidePanel(graphics, mouseX, mouseY);
        if (coordinateBoxesVisible && coordinateXBox != null && coordinateZBox != null) {
            coordinateXBox.render(graphics, mouseX, mouseY, partialTick);
            coordinateZBox.render(graphics, mouseX, mouseY, partialTick);
        }
        renderFooter(graphics, mouseX, mouseY);
        if (hasConfirmation()) {
            operationGuide.reset();
        } else {
            operationGuide.render(graphics, mapFont, mouseX, mouseY, workspace().frame().right(), workspace().titleY(),
                    Component.translatable(page == Page.BLOCKS ? "chunk_leap.guide.blocks" : "chunk_leap.guide.entities"));
        }
        if (statusFrames > 0) statusFrames--;
        renderEntityTooltip(graphics, mouseX, mouseY);
    }

    private int statusFrames;

    private void renderBlockSelection(ChunkMapRenderer renderer, GuiGraphics graphics,
                                      ChunkMapRenderer.Geometry g, int mouseX, int mouseY) {
        var candidate = blockGesture == null ? null : blockGesture.candidate;
        var draft = candidate == null ? selection.source() : candidate.replacement();
        var source = dimension.equals(draft.dimension()) ? draft.chunks() : Set.<ChunkPos>of();
        var shape = ChunkMapSelection.wireShape(draft);
        var anchor = selection.target();
        var target = anchor != null && dimension.equals(anchor.dimension()) ? anchor.place(shape) : null;
        var targetChunks = target == null ? Set.<ChunkPos>of() : Set.copyOf(target.chunks());
        renderer.renderSelection(graphics, g, source, targetChunks, candidate != null && !candidate.valid());

        if (shape != null && placingTarget && panButton == -1 && !hasConfirmation()
                && (blockGesture == null || blockGesture.sourceEdit == null && !blockGesture.dragged)
                && workspace().map().contains(mouseX, mouseY)) {
            var previewAnchor = targetAnchorAt(mouseX, mouseY);
            if (!previewAnchor.equals(anchor)) renderer.renderTargetPreview(graphics, g, previewAnchor.place(shape).chunks());
        }
        var sourceLabel = renderRegionLabel(graphics, g, source, false, null);
        renderRegionLabel(graphics, g, targetChunks, true, sourceLabel);
    }

    private @Nullable Rect renderRegionLabel(GuiGraphics graphics, ChunkMapRenderer.Geometry g,
                                             Set<ChunkPos> chunks, boolean target, @Nullable Rect avoid) {
        var visible = chunks.stream().filter(chunk -> chunk.x >= g.minVisibleChunkX()
                        && chunk.x <= g.maxVisibleChunkX() && chunk.z >= g.minVisibleChunkZ()
                        && chunk.z <= g.maxVisibleChunkZ())
                .min(Comparator.comparingInt((ChunkPos chunk) -> chunk.z).thenComparingInt(chunk -> chunk.x)).orElse(null);
        if (visible == null || g.height() < 16) return null;
        var label = Component.translatable(target ? "chunk_leap.region.b" : "chunk_leap.region.a");
        var w = mapFont.width(label) + 6;
        if (w + 4 >= g.width()) return null;
        var x = Math.clamp((int) g.screenX(visible.x), g.left() + 2, g.right() - w - 2);
        var y = Math.clamp((int) g.screenZ(visible.z) - 14, g.top() + 2, g.bottom() - 14);
        if (avoid != null && x < avoid.right() && x + w > avoid.x() && y < avoid.bottom() && y + 12 > avoid.y()) {
            y = Math.clamp(avoid.bottom() + 2, g.top() + 2, g.bottom() - 14);
        }
        var rect = new Rect(x, y, w, 12);
        fill(graphics, rect, 0xCF151C20);
        graphics.drawString(mapFont, label, x + 3, y + 2, target ? ACCENT : TEXT, false);
        return rect;
    }

    private ChunkMapSelection.Anchor targetAnchorAt(double mouseX, double mouseY) {
        return new ChunkMapSelection.Anchor(dimension, chunkAt(mouseX, mouseY));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (ChunkLeapGodView.isActive()) return;
        renderBlurredBackground(partialTick);
        renderTransparentBackground(graphics);
    }

    private void renderHeader(GuiGraphics graphics, int mouseX, int mouseY) {
        var frame = workspace().frame();
        SkillChromeDraw.drawTerminalFrame(graphics, frame.x(), frame.y(), frame.width(), frame.height());
        SkillChromeDraw.drawTitleAccentTick(graphics, frame.x() + 6, frame.y() + 8, 10, ACCENT);
        graphics.fill(frame.x() + 8, workspace().headerBottom(), frame.right() - 8, workspace().headerBottom() + 1, SkillGuiTokens.DIVIDER_STRONG);
        var divider = (workspace().map().right() + workspace().summary().x()) / 2;
        graphics.fill(divider, workspace().headerBottom() + 2, divider + 1, workspace().footer().y() - 1, BORDER_DIM);
        var titleBounds = workspace().titleBounds();
        SkillTypography.drawLabel(graphics, mapFont, title, titleBounds.x(), titleBounds.y(),
                titleBounds.width(), titleBounds.height(), TEXT, mouseX, mouseY);

        var tabs = workspace().tabs();
        var half = tabs.width() / 2;
        control(graphics, "page_blocks", new Rect(tabs.x(), tabs.y(), half, tabs.height()),
                Component.translatable("chunk_leap.page.blocks"), page == Page.BLOCKS, mouseX, mouseY);
        control(graphics, "page_entities", new Rect(tabs.x() + half, tabs.y(), half, tabs.height()),
                Component.translatable("chunk_leap.page.entities"), page == Page.ENTITIES, mouseX, mouseY);

        var picker = workspace().dimensionPicker();
        if (picker.width() < 32) return;
        control(graphics, "dim_prev", new Rect(picker.x(), picker.y(), 12, picker.height()),
                Component.literal("‹"), false, mouseX, mouseY);
        control(graphics, "dim_next", new Rect(picker.right() - 12, picker.y(), 12, picker.height()),
                Component.literal("›"), false, mouseX, mouseY);
        var name = dimensionName(dimension);
        var view = Component.translatable("chunk_leap.view.dimension", name);
        var textWidth = picker.width() - 28;
        centered(graphics, mapFont.width(view) <= textWidth ? view : name, picker.x() + 14,
                workspace().titleY(), textWidth, DIM);
    }

    private void renderMapTools(GuiGraphics graphics, int mouseX, int mouseY) {
        var tools = workspace().tools();
        var y = SkillTypography.centerY(tools.y() + 3, CONTROL_H, mapFont);
        var label = page == Page.BLOCKS
                ? (placingTarget ? "chunk_leap.tool.place_b" : "chunk_leap.tool.select_a")
                : (selection.entity().source() == null ? "chunk_leap.tool.select_entity" : "chunk_leap.tool.place_entity");
        var reselect = Component.translatable("chunk_leap.entity.reselect");
        var showReselect = page == Page.ENTITIES && selection.entity().source() != null;
        var showSelfBtn = tools.width() >= 180;
        var selfW = showSelfBtn ? 18 : 0;
        var primaryControlsW = page == Page.BLOCKS ? 38 : showReselect
                ? Math.min(mapFont.width(reselect) + 8, tools.width() / 2) : 0;
        var controlsWidth = primaryControlsW + (showSelfBtn ? selfW + 3 : 0);
        var available = tools.width() - controlsWidth - 4;
        var current = Component.translatable(label);
        var hint = Component.translatable("chunk_leap.tool.coordinates", current);
        fitText(graphics, mapFont.width(hint) <= available ? hint : current, tools.x(), y, available, DIM);
        int cursorRight = tools.right();
        if (showSelfBtn) {
            cursorRight -= selfW;
            var selfRect = new Rect(cursorRight, tools.y() + 3, selfW, CONTROL_H);
            control(graphics, "jump_self", selfRect, Component.literal("⌖"), false, mouseX, mouseY);
            if (selfRect.contains(mouseX, mouseY)) {
                graphics.renderTooltip(mapFont, Component.translatable("chunk_leap.status.moved"), mouseX, mouseY);
            }
            cursorRight -= 3;
        }
        if (page == Page.BLOCKS) {
            control(graphics, "slot_source", new Rect(cursorRight - 38, tools.y() + 3, 18, CONTROL_H),
                    Component.literal("A"), !placingTarget, mouseX, mouseY);
            control(graphics, "slot_target", new Rect(cursorRight - 18, tools.y() + 3, 18, CONTROL_H),
                    Component.literal("B"), placingTarget, mouseX, mouseY);
        } else if (showReselect) {
            control(graphics, "entity_reset", new Rect(cursorRight - primaryControlsW, tools.y() + 3, primaryControlsW,
                    CONTROL_H), reselect, false, mouseX, mouseY);
        }
    }

    private void control(GuiGraphics graphics, String id, Rect rect, Component label,
                         boolean active, int mouseX, int mouseY) {
        buttonRects.put(id, rect);
        var hover = rect.contains(mouseX, mouseY);
        SkillChromeDraw.drawPlaneControl(graphics, rect.x(), rect.y(), rect.width(), rect.height(),
                true, active, hover, false, ACCENT);
        centered(graphics, label, rect.x() + 2, SkillTypography.centerY(rect.y(), rect.height(), mapFont),
                rect.width() - 4, active || hover ? TEXT : DIM);
    }

    private void centered(GuiGraphics graphics, Component label, int x, int y, int available, int color) {
        fitText(graphics, label, x + Math.max(0, (available - mapFont.width(label)) / 2), y, available, color);
    }

    private void fitText(GuiGraphics graphics, Component label, int x, int y, int available, int color) {
        if (available <= 0) return;
        if (mapFont.width(label) <= available) {
            graphics.drawString(mapFont, label, x, y, color, false);
        } else {
            var ellipsisWidth = mapFont.width("…");
            if (available < ellipsisWidth) return;
            var shortened = mapFont.plainSubstrByWidth(label.getString(), available - ellipsisWidth);
            graphics.drawString(mapFont, shortened + "…", x, y, color, false);
        }
    }

    private static void fill(GuiGraphics graphics, Rect rect, int color) {
        graphics.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), color);
    }

    private static Component dimensionName(ResourceKey<Level> dimension) {
        if (dimension.equals(Level.OVERWORLD)) return Component.translatable("chunk_leap.view.overworld");
        if (dimension.equals(Level.NETHER)) return Component.translatable("chunk_leap.view.nether");
        if (dimension.equals(Level.END)) return Component.translatable("chunk_leap.view.end");
        return Component.literal(dimension.location().toString());
    }

    private void renderCompass(GuiGraphics graphics, ChunkMapRenderer.Geometry g) {
        if (g.height() < 32) return;
        var x = g.right() - 20;
        var y = g.top() + 9;
        graphics.fill(x - 7, y - 3, x + 8, y + 24, INSET);
        graphics.fill(x, y, x + 1, y + 13, TEXT);
        for (var step = 1; step <= 3; step++) {
            graphics.fill(x - step, y + step, x - step + 1, y + step + 1, TEXT);
            graphics.fill(x + step, y + step, x + step + 1, y + step + 1, TEXT);
        }
        centered(graphics, Component.translatable("chunk_leap.view.north"), x - 7, y + 14, 15, TEXT);
    }

    private void updateHoverInspection(ChunkMapRenderer.Geometry g, int mouseX, int mouseY) {
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        if (!inside(mouseX, mouseY, g.left(), g.top(), g.width(), g.height())) {
            hoveredChunk = Long.MIN_VALUE;
            return;
        }
        var chunk = chunkAt(mouseX, mouseY);
        var key = ChunkPos.asLong(chunk.x, chunk.z);
        hoveredChunk = key;
        if (key == inspectedChunk) return;
        var dimensionId = dimension.location().toString();
        if (ChunkMapClientState.inspection(dimensionId, chunk.x, chunk.z) != null) {
            inspectedChunk = key;
            return;
        }
        var now = System.currentTimeMillis();
        if (now - lastInspectRequestMs < 250L) return;
        lastInspectRequestMs = now;
        inspectedChunk = key;
        MisakaNetworkClient.send(new ChunkLeapPackets.InspectRequestPacket(
                dimensionId, chunk.x, chunk.z));
    }

    private void renderInspection(GuiGraphics graphics, int x, int y) {
        if (hoveredChunk == Long.MIN_VALUE) return;
        var chunk = new ChunkPos(hoveredChunk);
        var report = ChunkMapClientState.inspection(
                dimension.location().toString(), chunk.x, chunk.z);
        graphics.drawString(mapFont, Component.translatable("chunk_leap.inspect.title"), x, y, DIM);
        y += 10;
        graphics.drawString(mapFont, Component.translatable("chunk_leap.inspect.chunk", chunk.x, chunk.z),
                x, y, ACCENT);
        y += 10;
        if (report == null) {
            graphics.drawString(mapFont, Component.translatable("chunk_leap.inspect.pending"), x, y, MUTED);
            return;
        }
        if (!report.loaded()) {
            graphics.drawString(mapFont, Component.translatable("chunk_leap.inspect.unloaded"), x, y, MUTED);
            return;
        }
        var surface = Component.translatable("chunk_leap.inspect.surface",
                shortId(report.surfaceBlock()), report.surfaceY());
        graphics.drawString(mapFont, surface, x, y, TEXT);
        y += 10;
        if (!report.biome().isEmpty()) {
            graphics.drawString(mapFont, Component.translatable("chunk_leap.inspect.biome", shortId(report.biome())),
                    x, y, TEXT);
            y += 10;
        }
        graphics.drawString(mapFont, Component.translatable("chunk_leap.inspect.entities", report.entityCount()),
                x, y, TEXT);
        y += 11;
        for (var entry : report.palette()) {
            graphics.drawString(mapFont, Component.literal("· " + shortId(entry.blockId()) + " ×" + entry.count()),
                    x, y, MUTED);
            y += 9;
        }
    }

    private static String shortId(String id) {
        var colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }
    private void renderSidePanel(GuiGraphics graphics, int mouseX, int mouseY) {
        var rail = workspace().summary();
        var x = rail.x();
        var y = rail.y();
        var w = rail.width();
        var blocks = page == Page.BLOCKS;
        fitText(graphics, Component.translatable(blocks ? "chunk_leap.side.swap" : "chunk_leap.side.teleport"),
                x, y, w, TEXT);
        var rowHeight = rail.height() < 112 ? 20 : 23;
        var rowA = new Rect(x, y + 13, w, rowHeight);
        var rowB = new Rect(x, rowA.bottom() + 3, w, rowHeight);
        if (blocks) {
            var source = sourceShape();
            renderRegionRow(graphics, rowA, source, false, mouseX, mouseY);
            renderRegionRow(graphics, rowB, targetShape(source), true, mouseX, mouseY);
        } else {
            renderEntityDetails(graphics, rowA, rowB);
        }

        var cursor = rowB.bottom() + 5;
        if (cursor < rail.bottom()) graphics.fill(x, cursor, rail.right(), cursor + 1, BORDER_DIM);
        cursor += 6;
        coordinateBoxesVisible = cursor + 29 <= rail.bottom();
        var coordinateXBox = Objects.requireNonNull(this.coordinateXBox);
        var coordinateZBox = Objects.requireNonNull(this.coordinateZBox);
        coordinateXBox.visible = coordinateBoxesVisible;
        coordinateZBox.visible = coordinateBoxesVisible;
        if (coordinateBoxesVisible) {
            fitText(graphics, Component.translatable("chunk_leap.coord.label"), x, cursor, w, DIM);
            cursor += 12;
            var half = (w - 4) / 2;
            renderCoordinateField(graphics, "X", new Rect(x, cursor, half, CONTROL_H), coordinateXBox);
            renderCoordinateField(graphics, "Z", new Rect(x + half + 4, cursor, w - half - 4, CONTROL_H),
                    coordinateZBox);
            cursor += CONTROL_H + 5;
        } else {
            clearCoordinateFocus();
        }

        if (cursor + 13 > rail.bottom()) return;
        var map = ChunkMapClientState.map(dimension.location().toString());
        var total = map.total();
        var loaded = map.loaded();
        if (total <= 0) {
            var visible = visibleRegion();
            total = (int) visible.chunkCount();
            loaded = total - ChunkMapClientState.missingTileCount(dimension, visible);
        }
        fitText(graphics, Component.translatable("chunk_leap.side.loaded", loaded, total), x, cursor, w, DIM);
        if (loaded < total && total > 0) {
            graphics.fill(x, cursor + 11, rail.right(), cursor + 12, BORDER_DIM);
            graphics.fill(x, cursor + 11, x + w * loaded / total, cursor + 12, TEXT);
        }
        cursor += 17;
        if (cursor + mapFont.lineHeight <= rail.bottom()) {
            graphics.enableScissor(x, cursor, rail.right(), rail.bottom());
            renderInspection(graphics, x, cursor);
            graphics.disableScissor();
        }
    }

    private void renderCoordinateField(GuiGraphics graphics, String axis, Rect rect, EditBox box) {
        SkillChromeDraw.drawUnderlineInput(graphics, rect.x(), rect.y(), rect.width(), rect.height(), box.isFocused(), false, ACCENT);
        int textY = SkillTypography.centerY(rect.y(), rect.height(), mapFont);
        graphics.drawString(mapFont, axis, rect.x() + 4, textY, DIM, false);
        box.setX(rect.x() + 14);
        box.setY(textY);
        box.setWidth(rect.width() - 16);
    }

    private void renderRegionRow(GuiGraphics graphics, Rect row, @Nullable ChunkLeapSelection shape,
                                 boolean target, int mouseX, int mouseY) {
        var label = Component.translatable(target ? "chunk_leap.region.b" : "chunk_leap.region.a");
        if (shape == null) {
            renderSummaryRow(graphics, row, label, Component.translatable("chunk_leap.region.none"), null,
                    target, false);
            return;
        }
        buttonRects.put(target ? "region_target" : "region_source", row);
        var bounds = shape.bounds();
        var size = Component.translatable("chunk_leap.region.count", shape.count(), bounds.width(), bounds.height());
        renderSummaryRow(graphics, row, label, dimensionName(shape.dimension()), size, target,
                row.contains(mouseX, mouseY));
    }

    private void renderSummaryRow(GuiGraphics graphics, Rect row, Component label, Component value,
                                  @Nullable Component detail, boolean target, boolean hover) {
        fill(graphics, row, hover ? 0x28FFFFFF : INSET);
        if (target) graphics.fill(row.x(), row.y(), row.x() + 1, row.bottom(), ACCENT);
        var x = row.x() + 5;
        var valueX = x + mapFont.width(label) + 6;
        var remaining = row.right() - valueX - 4;
        var singleLine = detail == null || mapFont.width(value) + 7 + mapFont.width(detail) <= remaining;
        var textY = row.y() + (singleLine ? 8 : 3);
        graphics.drawString(mapFont, label, x, textY, target ? ACCENT : TEXT, false);
        fitText(graphics, value, valueX, textY, remaining, DIM);
        if (detail != null) {
            var detailX = singleLine ? valueX + mapFont.width(value) + 7 : valueX;
            fitText(graphics, detail, detailX, singleLine ? textY : textY + 10, row.right() - detailX - 4, TEXT);
        }
    }
    private record Validation(boolean valid, Component component) {
    }

    private Validation validationMessage() {
        if (pendingTeleportId != null) return new Validation(false, Component.translatable("chunk_leap.validate.preparing"));
        if (pendingOpId != null) {
            var progress = ChunkMapClientState.preloadProgress(pendingOpId);
            if (progress == null) {
                return new Validation(false, Component.translatable("chunk_leap.validate.preparing"));
            }
            if (!progress.ready()) {
                return new Validation(false, Component.translatable("chunk_leap.validate.preloading",
                        Math.round(progress.fraction() * 100)));
            }
            return new Validation(false, Component.translatable("chunk_leap.validate.committing"));
        }
        if (page == Page.ENTITIES) {
            var draft = selection.entity();
            if (draft.source() == null) return new Validation(false, Component.translatable("chunk_leap.validate.entity_none"));
            if (draft.target() == null) return new Validation(false, Component.translatable("chunk_leap.validate.entity_pick_destination"));
            if (draft.source().structure() != null && !draft.source().dimension().equals(ChunkMapViewClient.playerDimension())) {
                return new Validation(false, Component.translatable("chunk_leap.reason.structure_dimension"));
            }
            return new Validation(true, Component.translatable("chunk_leap.validate.entity_ready"));
        }
        var source = sourceShape();
        var target = targetShape(source);
        if (source == null) return new Validation(false, Component.translatable("chunk_leap.validate.no_source"));
        if (target == null) return new Validation(false, Component.translatable("chunk_leap.validate.no_target"));
        var max = ChunkMapSelection.blockLimit(ChunkLeapClientConfig.maxRegionChunks());
        if (source.count() > max) return new Validation(false, Component.translatable("chunk_leap.validate.too_large", max));
        if (source.dimension().equals(target.dimension()) && source.chunks().stream().anyMatch(target.chunks()::contains)) {
            return new Validation(false, Component.translatable("chunk_leap.reason.overlap"));
        }
        if (source.dimension().equals(dimension)) {
            var missing = ChunkMapClientState.missingTileCount(source.dimension(), source.bounds());
            if (missing > 0) {
                return new Validation(false,
                        Component.translatable("chunk_leap.validate.loading", missing));
            }
        }
        if (target.dimension().equals(dimension)) {
            var targetMissing =
                    ChunkMapClientState.missingTileCount(target.dimension(), target.bounds());
            if (targetMissing > 0) {
                return new Validation(false,
                        Component.translatable("chunk_leap.validate.loading", targetMissing));
            }
        }
        return new Validation(true, Component.translatable("chunk_leap.validate.ok"));
    }

    private @Nullable ChunkLeapSelection sourceShape() {
        return ChunkMapSelection.wireShape(selection.source());
    }

    private @Nullable ChunkLeapSelection targetShape(@Nullable ChunkLeapSelection source) {
        var anchor = selection.target();
        return anchor == null ? null : anchor.place(source);
    }

    private void renderFooter(GuiGraphics graphics, int mouseX, int mouseY) {
        var footer = workspace().footer();
        var confirming = hasConfirmation();
        var label = Component.translatable(confirming ? "chunk_leap.action.confirm" :
                page == Page.BLOCKS ? "chunk_leap.action.swap" : "chunk_leap.action.teleport");
        var actionLimit = footer.width() / 2;
        var actionWidth = Math.clamp(mapFont.width(label) + 12, Math.min(64, actionLimit), actionLimit);
        var action = new Rect(footer.right() - actionWidth - 6, footer.y() + 5, actionWidth, 18);
        executeRect = action;
        var validation = validationMessage();
        var hover = action.contains(mouseX, mouseY);
        graphics.fill(footer.x() + 8, footer.y(), footer.right() - 8, footer.y() + 1, BORDER_DIM);
        SkillChromeDraw.drawPlaneControl(graphics, action.x(), action.y(), action.width(), action.height(),
                validation.valid(), false, validation.valid() && hover, true, ACCENT);
        centered(graphics, label, action.x() + 3, SkillTypography.centerY(action.y(), action.height(), mapFont),
                action.width() - 6, validation.valid() ? TEXT : MUTED);

        var source = sourceShape();
        var cost = page == Page.ENTITIES ? ChunkLeapCost.forEntityTeleport()
                : ChunkLeapCost.forSwap(source == null ? 0 : source.count(), 0);
        var info = Component.translatable(page == Page.ENTITIES ? "chunk_leap.cost.entity" : "chunk_leap.cost.minimum", cost);
        var showFlash = !confirming && pendingOpId == null && pendingTeleportId == null && statusFrames > 0;
        var status = confirming ? Component.translatable(page == Page.ENTITIES
                ? "chunk_leap.confirm_entity.title" : "chunk_leap.confirm.title")
                : showFlash ? statusMessage : validation.component();
        var x = footer.x() + 10;
        var available = action.x() - x - 6;
        var color = showFlash ? statusColor : TEXT;
        graphics.fill(x - 4, footer.y() + 6, x - 3, footer.bottom() - 6, confirming || validation.valid() ? ACCENT : BORDER_DIM);
        var inline = !confirming && mapFont.width(status) + mapFont.width(info) + 18 <= available;
        var textY = footer.y() + (inline ? 10 : 5);
        fitText(graphics, status, x, textY, available, color);
        if (confirming) {
            fitText(graphics, Component.translatable("chunk_leap.confirm.keys"), x, textY + 10, available, DIM);
        } else {
            var costX = inline ? x + mapFont.width(status) + 12 : x;
            if (inline) graphics.fill(costX - 6, textY + 1, costX - 5, textY + 8, BORDER_DIM);
            fitText(graphics, info, costX, inline ? textY : textY + 10, available - (costX - x), DIM);
        }
    }

    private static void border(GuiGraphics graphics, int x, int y, int w, int h) {
        SkillChromeDraw.strokeRectExact(graphics, x, y, w, h, BORDER_DIM);
    }

    private static boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        var mouseX = event.x();
        var mouseY = event.y();

        if (ChunkLeapGodView.isActive()) {
            return true;
        }

        var leftClick = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
        var execute = leftClick && executeRect != null && executeRect.contains(mouseX, mouseY);
        if (execute) {
            ClientUtil.playDownSound();
            clearCoordinateFocus();
            requestExecution();
            return true;
        }
        if (blockGesture != null || panButton != -1) return true;

        if (leftClick && (focusCoordinateBox(event, coordinateXBox)
                || focusCoordinateBox(event, coordinateZBox))) {
            return true;
        }
        clearCoordinateFocus();

        for (var entry : buttonRects.entrySet()) {
            var r = entry.getValue();
            if (!r.contains(mouseX, mouseY)) continue;
            if (!leftClick) return true;
            ClientUtil.playDownSound();
            switch (entry.getKey()) {
                case "dim_prev" -> cycleDimension(-1);
                case "dim_next" -> cycleDimension(1);
                case "page_blocks" -> switchPage(Page.BLOCKS);
                case "page_entities" -> switchPage(Page.ENTITIES);
                case "slot_source" -> selectSourceSlot();
                case "slot_target" -> selectTargetSlot();
                case "jump_self" -> jumpToPlayer(true);
                case "region_source" -> focusRegion(sourceShape());
                case "region_target" -> focusRegion(targetShape(sourceShape()));
                case "entity_reset" -> {
                    selection.selectEntity(null);
                    cancelConfirmation();
                }
                default -> {
                    return super.mouseClicked(event, doubleClick);
                }
            }
            return true;
        }

        var g = geometry();
        if (inside(mouseX, mouseY, g.left(), g.top(), g.width(), g.height())) {
            if (leftClick && page == Page.BLOCKS && event.hasControlDown()) {
                beginBlockGesture(mouseX, mouseY, event.hasShiftDown()
                        ? ChunkMapSelection.SourceGesture.SUBTRACT : ChunkMapSelection.SourceGesture.CONTROL);
            } else if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT
                    || event.button() == InputConstants.MOUSE_BUTTON_MIDDLE || leftClick && event.hasShiftDown()) {
                panButton = event.button();
            } else if (leftClick) {
                if (page == Page.ENTITIES) {
                    handleEntityClick(mouseX, mouseY);
                } else {
                    beginBlockGesture(mouseX, mouseY, placingTarget ? null : ChunkMapSelection.SourceGesture.REPLACE);
                }
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void switchPage(Page next) {
        if (page == next) return;
        cancelConfirmation();
        cancelMapGesture();
        operationGuide.reset();
        page = next;
        buttonRects.remove("slot_source");
        buttonRects.remove("slot_target");
    }

    private void focusRegion(@Nullable ChunkLeapSelection shape) {
        if (shape == null) return;
        switchDimension(shape.dimension());
        var bounds = shape.bounds();
        panChunkX = ((double) bounds.minChunkX() + bounds.maxChunkX() + 1) / 2;
        panChunkZ = ((double) bounds.minChunkZ() + bounds.maxChunkZ() + 1) / 2;
        syncAnchor();
    }

    private void selectSourceSlot() {
        switchPage(Page.BLOCKS);
        cancelConfirmation();
        cancelMapGesture();
        placingTarget = false;
    }

    private void selectTargetSlot() {
        switchPage(Page.BLOCKS);
        cancelConfirmation();
        cancelMapGesture();
        placingTarget = !selection.source().chunks().isEmpty();
        if (placingTarget) flash("chunk_leap.status.pick_target", MUTED);
    }

    private void cancelMapGesture() {
        blockGesture = null;
        panButton = -1;
    }

    private void beginBlockGesture(double x, double y, ChunkMapSelection.@Nullable SourceGesture mode) {
        blockGesture = new BlockGesture(selection.source(), dimension, chunkAt(x, y), x, y, mode,
                ChunkLeapClientConfig.maxRegionChunks());
        blockGesture.update(x, y, blockGesture.anchor);
    }

    private static final class BlockGesture {
        private final ChunkMapSelection.Source original;
        private final ResourceKey<Level> dimension;
        private final ChunkPos anchor;
        private final double startX;
        private final double startY;
        private final ChunkMapSelection.@Nullable SourceGesture sourceEdit;
        private final int limit;
        private ChunkMapSelection.@Nullable Candidate candidate;
        private @Nullable ChunkPos endpoint;
        private boolean dragged;

        private BlockGesture(ChunkMapSelection.Source original, ResourceKey<Level> dimension, ChunkPos anchor,
                             double startX, double startY, ChunkMapSelection.@Nullable SourceGesture sourceEdit, int limit) {
            this.original = original;
            this.dimension = dimension;
            this.anchor = anchor;
            this.startX = startX;
            this.startY = startY;
            this.sourceEdit = sourceEdit;
            this.limit = limit;
        }

        private void update(double mouseX, double mouseY, ChunkPos current) {
            var dx = mouseX - startX;
            var dy = mouseY - startY;
            var wasDragged = dragged;
            dragged |= dx * dx + dy * dy >= DRAG_THRESHOLD_SQUARED || !anchor.equals(current);
            if (sourceEdit != null && (candidate == null || wasDragged != dragged || !current.equals(endpoint))) {
                candidate = sourceEdit.candidate(original, dimension, anchor, current, dragged, limit);
                endpoint = current;
            }
        }
    }

    private boolean focusCoordinateBox(MouseButtonEvent event, @Nullable EditBox box) {
        if (!coordinateBoxesVisible || box == null || !box.isMouseOver(event.x(), event.y())) return false;
        setCoordinateFocus(box);
        box.mouseClicked(event.x(), event.y(), event.button());
        return true;
    }

    private void setCoordinateFocus(EditBox box) {
        setFocused(box);
        if (coordinateXBox != null) coordinateXBox.setFocused(box == coordinateXBox);
        if (coordinateZBox != null) coordinateZBox.setFocused(box == coordinateZBox);
    }

    private void clearCoordinateFocus() {
        if (coordinateXBox != null) coordinateXBox.setFocused(false);
        if (coordinateZBox != null) coordinateZBox.setFocused(false);
        if (getFocused() == coordinateXBox || getFocused() == coordinateZBox) {
            setFocused(null);
        }
    }

    private boolean coordinateInputFocused() {
        return coordinateXBox != null && coordinateXBox.isFocused()
                || coordinateZBox != null && coordinateZBox.isFocused();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        var g = geometry();
        if (ChunkLeapGodView.isActive()) {
            cancelMapGesture();
            return true;
        }
        if (event.button() == panButton) {
            panChunkX -= dx / g.chunkSize();
            panChunkZ -= dy / g.chunkSize();
            viewClient.invalidate();
            ensureAnchorCoversView();
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && blockGesture != null) {
            updateBlockGesture(blockGesture, event);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    private void updateBlockGesture(BlockGesture gesture, MouseButtonEvent event) {
        var g = geometry();
        var x = Math.clamp(event.x(), g.left(), Math.nextDown((double) g.right()));
        var y = Math.clamp(event.y(), g.top(), Math.nextDown((double) g.bottom()));
        gesture.update(event.x(), event.y(), chunkAt(x, y));
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (ChunkLeapGodView.isActive()) {
            cancelMapGesture();
            return true;
        }
        if (event.button() == panButton) {
            panButton = -1;
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && blockGesture != null) {
            var gesture = blockGesture;
            updateBlockGesture(gesture, event);
            blockGesture = null;
            var candidate = gesture.candidate;
            if (candidate != null) {
                applySourceGesture(gesture, candidate);
            } else {
                var g = geometry();
                if (!gesture.dragged && inside(event.x(), event.y(), g.left(), g.top(), g.width(), g.height())
                        && selection.setTarget(targetAnchorAt(event.x(), event.y()))) {
                        SkillSoundClient.playLocal(SkillSounds.CHUNK_LEAP_SELECT);
                    flash("chunk_leap.status.target_set", MUTED);
                }
            }
            return true;
        }
        return super.mouseReleased(event);
    }

    private void applySourceGesture(BlockGesture gesture, ChunkMapSelection.Candidate candidate) {
        var rejection = candidate.rejection();
        if (rejection != null) {
            flash(rejectionMessage(rejection, gesture.limit), DANGER);
            return;
        }
        var changed = selection.apply(candidate);
        if (selection.source().chunks().isEmpty()) {
            placingTarget = false;
        } else if (gesture.sourceEdit == ChunkMapSelection.SourceGesture.REPLACE
                || changed && candidate.original().chunks().isEmpty()) {
            placingTarget = true;
            flash(selection.target() == null ? "chunk_leap.status.pick_target" : "", MUTED);
        } else if (changed && gesture.sourceEdit == ChunkMapSelection.SourceGesture.CONTROL && !gesture.dragged) {
            flash(candidate.replacement().chunks().contains(gesture.anchor)
                    ? "chunk_leap.status.chunk_added" : "chunk_leap.status.chunk_removed", MUTED);
        }
    }

    private static Component rejectionMessage(ChunkMapSelection.Rejection reason, int limit) {
        return switch (reason) {
            case WRONG_DIMENSION -> Component.translatable("chunk_leap.validate.source_dimension");
            case COUNT -> Component.translatable("chunk_leap.validate.too_large", ChunkMapSelection.blockLimit(limit));
            case SPAN -> Component.translatable("chunk_leap.validate.selection_span", ChunkLeapSelection.MAX_OFFSET);
        };
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (ChunkLeapGodView.isActive()) {
            if (scrollY != 0) {
                ChunkLeapGodView.adjustHeight(scrollY < 0);
                flash("chunk_leap.status.height", MUTED);
            }
            return true;
        }
        var g = geometry();
        if (!inside(mouseX, mouseY, g.left(), g.top(), g.width(), g.height())) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        var factor = scrollY > 0 ? 1.15 : 1 / 1.15;
        var before = chunkAt(mouseX, mouseY);
        zoom = clampZoom(zoom * factor);
        var after = chunkAt(mouseX, mouseY);
        panChunkX += before.x - after.x;
        panChunkZ += before.z - after.z;
        ensureAnchorCoversView();
        viewClient.invalidate();
        return true;
    }

    private void ensureAnchorCoversView() {
        if (mapTexture == null) return;
        var visible = visibleRegion();
        if (!mapTexture.coversWithMargin(visible.minChunkX(), visible.minChunkZ(),
                visible.maxChunkX(), visible.maxChunkZ(), ANCHOR_MARGIN_CHUNKS)) {
            syncAnchor();
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (coordinateInputFocused()) {
            if (event.key() == InputConstants.KEY_ESCAPE) {
                clearCoordinateFocus();
                return true;
            }
            if (event.key() == InputConstants.KEY_TAB) {
                var xBox = Objects.requireNonNull(coordinateXBox);
                setCoordinateFocus(xBox.isFocused() ? Objects.requireNonNull(coordinateZBox) : xBox);
                return true;
            }
            if (event.key() == InputConstants.KEY_RETURN
                    || event.key() == InputConstants.KEY_NUMPADENTER) {
                submitCoordinates();
                return true;
            }
            return super.keyPressed(event);
        }
        if (handlePanKey(event.key())) return true;
        if (ChunkLeapGodView.isActive()) {
            if (event.key() == InputConstants.KEY_C || event.key() == InputConstants.KEY_ESCAPE) exitGodView();
            return true;
        }
        switch (event.key()) {
            case InputConstants.KEY_TAB -> {
                switchPage(page == Page.BLOCKS ? Page.ENTITIES : Page.BLOCKS);
                return true;
            }
            case InputConstants.KEY_1 -> {
                selectSourceSlot();
                return true;
            }
            case InputConstants.KEY_2 -> {
                selectTargetSlot();
                return true;
            }
            case InputConstants.KEY_LBRACKET -> {
                cycleDimension(-1);
                return true;
            }
            case InputConstants.KEY_RBRACKET -> {
                cycleDimension(1);
                return true;
            }
            case InputConstants.KEY_T -> {
                teleportToHovered();
                return true;
            }
            case InputConstants.KEY_F5 -> {
                refreshMapCache();
                return true;
            }
            case InputConstants.KEY_C -> {
                toggleGodView();
                return true;
            }
            case InputConstants.KEY_R -> {
                cancelConfirmation();
                cancelMapGesture();
                selection.clear();
                placingTarget = false;
                return true;
            }
            case InputConstants.KEY_F -> {
                zoom = minZoom();
                jumpToPlayer(true);
                syncAnchor();
                return true;
            }
            case InputConstants.KEY_G -> {
                var own = ChunkMapViewClient.playerDimension();
                switchDimension(own);
                var player = Objects.requireNonNull(minecraft).player;
                if (player != null) {
                    panChunkX = player.chunkPosition().x;
                    panChunkZ = player.chunkPosition().z;
                }
                syncAnchor();
                return true;
            }
            case InputConstants.KEY_EQUALS -> {
                zoom = clampZoom(zoom * 1.15);
                ensureAnchorCoversView();
                viewClient.invalidate();
                return true;
            }
            case InputConstants.KEY_MINUS -> {
                zoom = clampZoom(zoom / 1.15);
                ensureAnchorCoversView();
                viewClient.invalidate();
                return true;
            }
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                requestExecution();
                return true;
            }
            case InputConstants.KEY_ESCAPE -> {
                if (ChunkLeapGodView.isActive()) {
                    exitGodView();
                    return true;
                }
                if (hasConfirmation()) {
                    cancelConfirmation();
                    flash("chunk_leap.status.cancelled", MUTED);
                    return true;
                }
                onClose();
                return true;
            }
            default -> {
            }
        }
        return super.keyPressed(event);
    }

    private Confirmation fingerprint() {
        if (page == Page.BLOCKS) {
            return new Confirmation(page, selection.source(), selection.target(), ChunkLeapClientConfig.movePlayers(), null, false);
        }
        var draft = selection.entity();
        var align = draft.source() != null && draft.source().structure() != null
                && (InputConstants.isKeyDown(Objects.requireNonNull(minecraft).getWindow().getWindow(), InputConstants.KEY_LSHIFT)
                || InputConstants.isKeyDown(Objects.requireNonNull(minecraft).getWindow().getWindow(), InputConstants.KEY_RSHIFT));
        return new Confirmation(page, null, null, false, draft, align);
    }

    private boolean hasConfirmation() {
        if (confirmation != null && (Util.getMillis() >= confirmationUntil
                || !confirmation.equals(fingerprint()))) cancelConfirmation();
        return confirmation != null;
    }

    private void cancelConfirmation() {
        confirmation = null;
    }

    private void requestExecution() {
        if (ChunkLeapGodView.isActive() || blockGesture != null || panButton != -1) return;
        var result = validationMessage();
        if (!result.valid()) {
            statusMessage = result.component();
            statusColor = DANGER;
            statusFrames = 90;
            return;
        }
        var operation = fingerprint();
        if (ChunkLeapClientConfig.confirmSwap() && !hasConfirmation()) {
            confirmation = operation;
            confirmationUntil = Util.getMillis() + 10_000;
            operationGuide.reset();
            return;
        }
        cancelConfirmation();
        commit(operation);
    }

    private void commit(Confirmation operation) {
        if (operation.page() == Page.ENTITIES) {
            var entity = Objects.requireNonNull(operation.entity());
            var source = Objects.requireNonNull(entity.source());
            var target = Objects.requireNonNull(entity.target());
            pendingTeleportId = UUID.randomUUID();
            teleportDeadline = Util.getMillis() + 30_000;
            var targetId = target.dimension().location().toString();
            var packet = source.structure() == null
                    ? ChunkLeapPackets.EntityTeleportPacket.forEntity(pendingTeleportId, Objects.requireNonNull(source.uuid()),
                            source.dimension().location().toString(), targetId, target.x(), target.z())
                    : ChunkLeapPackets.EntityTeleportPacket.forStructure(pendingTeleportId, source.markerId(), targetId,
                            target.x(), target.z(), source.structure(), operation.alignDirection());
            MisakaNetworkClient.send(packet);
            flash("chunk_leap.status.entity_requested", MUTED);
            return;
        }
        var source = ChunkMapSelection.wireShape(Objects.requireNonNull(operation.source()));
        var target = Objects.requireNonNull(operation.anchor()).place(source);
        if (source == null) return;
        pendingOpId = UUID.randomUUID();
        MisakaNetworkClient.send(new ChunkLeapPackets.SwapRequestPacket(pendingOpId, source,
                target.dimension(), target.originChunkX(), target.originChunkZ(),
                operation.movePlayers()));
        flash("chunk_leap.status.requested", MUTED);
    }

    private void handleEntityClick(double mouseX, double mouseY) {
        if (renderer == null) return;
        var draft = selection.entity();
        if (draft.source() == null) {
            var picked = renderer.pickMarker(geometry(), mouseX, mouseY, dimension);
            if (picked == null || picked.entityUuid() == null && picked.structure() == null) {
                flash("chunk_leap.status.entity_none", DANGER);
                return;
            }
            selection.selectEntity(new ChunkMapSelection.EntitySource(dimension, picked.entityUuid(), picked.structure(),
                    picked.entityId(), picked.typeId(), picked.blockX(), picked.blockZ()));
            cancelConfirmation();
            flash("chunk_leap.status.entity_picked", MUTED);
            return;
        }
        if (!draft.acceptsDimension(dimension)) {
            flash("chunk_leap.reason.structure_dimension", DANGER);
            return;
        }
        if (selection.setEntityTarget(new ChunkMapSelection.EntityTarget(dimension, blockXAt(mouseX), blockZAt(mouseY)))) {
            SkillSoundClient.playLocal(SkillSounds.CHUNK_LEAP_SELECT);
            cancelConfirmation();
            flash("chunk_leap.status.target_set", MUTED);
        }
    }

    private int hoveredEntityId(double mouseX, double mouseY) {
        if (renderer == null) return -1;
        var hovered = renderer.hoveredMarker(geometry(), mouseX, mouseY, dimension);
        return hovered == null ? -1 : hovered.entityId();
    }

    private Component entityName(int typeId) {
        var type = BuiltInRegistries.ENTITY_TYPE.byId(typeId);
        return type == null ? Component.literal("?") : type.getDescription();
    }
    private void renderEntityTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (page != Page.ENTITIES || renderer == null) return;
        var hovered = renderer.hoveredMarker(geometry(), mouseX, mouseY, dimension);
        if (hovered == null) return;
        graphics.renderTooltip(mapFont, hovered.structure() == null ? entityName(hovered.typeId())
                : Component.translatable("chunk_leap.entity.physical_structure"), mouseX, mouseY);
    }

    private void renderEntityDetails(GuiGraphics graphics, Rect rowA, Rect rowB) {
        var draft = selection.entity();
        var source = draft.source();
        var sourceName = source == null ? Component.translatable("chunk_leap.region.none")
                : source.structure() == null ? entityName(source.typeId())
                : Component.translatable("chunk_leap.entity.physical_structure");
        if (rowA.bottom() <= workspace().summary().bottom()) {
            renderSummaryRow(graphics, rowA, Component.translatable("chunk_leap.region.a"), sourceName,
                    source == null ? null : dimensionName(source.dimension()), false, false);
        }
        var target = draft.target();
        var destination = target != null ? dimensionName(target.dimension()) : Component.translatable(source == null
                ? "chunk_leap.region.none" : draft.acceptsDimension(dimension)
                ? "chunk_leap.entity.pick_destination" : "chunk_leap.reason.structure_dimension");
        if (rowB.bottom() <= workspace().summary().bottom()) {
            renderSummaryRow(graphics, rowB, Component.translatable("chunk_leap.region.b"), destination,
                    target == null ? null : Component.literal("X " + target.x() + "  Z " + target.z()), true, false);
        }
    }

    private int selectedEntityId() {
        var source = selection.entity().source();
        if (source == null || !source.dimension().equals(dimension)) return -1;
        for (var marker : ChunkMapClientState.map(dimension.location().toString()).markers()) {
            if (source.matches(marker.entityUuid(), marker.structure())) return marker.entityId();
        }
        return -1;
    }
    private void toggleGodView() {
        if (ChunkLeapGodView.isActive()) {
            exitGodView();
            return;
        }
        if (hoveredChunk == Long.MIN_VALUE) {
            flash("chunk_leap.status.hover_first", DANGER);
            return;
        }
        var chunk = new ChunkPos(hoveredChunk);
        MisakaNetworkClient.send(new ChunkLeapPackets.GodViewRequestPacket(
                dimension.location().toString(),
                chunk.getMinBlockX() + 8, chunk.getMinBlockZ() + 8, true));
        flash("chunk_leap.status.god_view_requested", MUTED);
    }

    private void exitGodView() {
        ChunkLeapGodViewClient.reset();
        MisakaNetworkClient.send(new ChunkLeapPackets.GodViewRequestPacket(
                dimension.location().toString(), 0, 0, false));
        viewClient.invalidate();
        flash("chunk_leap.status.god_view_left", MUTED);
    }

    private void renderGodViewOverlay(GuiGraphics graphics) {
        var label = Component.translatable("chunk_leap.god_view.caption");
        var padding = 6;
        var boxW = mapFont.width(label) + padding * 2;
        var x = (width - boxW) / 2;
        graphics.fill(x, 6, x + boxW, 6 + 14, 0xA0101014);
        graphics.drawString(mapFont, label, x + padding, 10, ACCENT);
    }
    private boolean handlePanKey(int key) {
        double forward = 0;
        double strafe = 0;
        switch (key) {
            case InputConstants.KEY_W -> forward += 1;
            case InputConstants.KEY_S -> forward -= 1;
            case InputConstants.KEY_A -> strafe -= 1;
            case InputConstants.KEY_D -> strafe += 1;
            default -> {
                return false;
            }
        }
        if (ChunkLeapGodView.isActive()) {
            ChunkLeapGodView.move(forward, strafe);
            requestGodViewAtCurrentFocus();
            return true;
        }
        var step = 4.0;
        panChunkX += strafe * step;
        panChunkZ -= forward * step;
        viewClient.invalidate();
        ensureAnchorCoversView();
        return true;
    }

    private void requestGodViewAtCurrentFocus() {
        MisakaNetworkClient.send(new ChunkLeapPackets.GodViewRequestPacket(
                dimension.location().toString(),
                (int) Math.floor(ChunkLeapGodView.focusX()),
                (int) Math.floor(ChunkLeapGodView.focusZ()), true));
    }
    private void teleportToHovered() {
        if (hoveredChunk == Long.MIN_VALUE) {
            flash("chunk_leap.status.hover_first", DANGER);
            return;
        }
        if (pendingOpId != null) {
            flash("chunk_leap.validate.committing", DANGER);
            return;
        }
        var targetX = blockXAt(lastMouseX);
        var targetZ = blockZAt(lastMouseY);
        MisakaNetworkClient.send(new ChunkLeapPackets.PlayerTeleportPacket(
                dimension.location().toString(), targetX, targetZ));
        flash("chunk_leap.status.teleport_requested", MUTED);
    }

    private void refreshMapCache() {
        ChunkMapClientState.invalidateDimension(dimension.location().toString());
        viewClient.newEpoch();
        ChunkMapClientState.beginView(dimension, viewClient.epoch());
        syncAnchor();
        flash("chunk_leap.status.refreshed", MUTED);
    }
    private void flash(@Nullable String key, int color) {
        if (key == null || key.isEmpty()) {
            statusFrames = 0;
        } else {
            flash(Component.translatable(key), color);
        }
    }

    private void flash(Component message, int color) {
        statusMessage = message;
        statusColor = color;
        statusFrames = 120;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
