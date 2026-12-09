package org.academy.internal.client.gui.screen;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.internal.client.gui.AcademyGuiFont;
import org.academy.internal.client.ability.teleport.ChunkLeapClientConfig;
import org.academy.internal.client.ability.teleport.ChunkLeapTransition;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.ability.teleport.ChunkLeapGodViewClient;
import org.academy.internal.client.ability.teleport.ChunkMapTexture;
import org.academy.internal.client.ability.teleport.ChunkMapViewClient;
import org.academy.internal.client.gui.OperationGuideOverlay;
import org.academy.internal.client.gui.chrome.SkillChromeDraw;
import org.academy.internal.client.gui.chrome.SkillGuiTokens;
import org.academy.internal.client.gui.chrome.SkillTypography;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapCost;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapSelection;
import org.academy.internal.common.ability.teleport.map.ChunkMapClientState;
import org.academy.internal.gui.map.ChunkMapRenderer;
import org.academy.internal.gui.map.ChunkMapSelection;
import org.misaka.MisakaNetworkClient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Full-screen 区块跃迁 map: a zoomable, draggable chunk grid with box selection.
 *
 * <p>The shell is drawn immediately against {@link GuiGraphicsExtractor}; all rects are derived from
 * the window size each frame, so the layout adapts instead of overflowing on small windows. Everything
 * operable by keyboard (mode, slot, dimension) is also a clickable header button.
 *
 * <p>Input notes: {@code mouseDragged(event, dx, dy)} receives per-frame deltas in {@code dx/dy} and
 * the current position in {@code event.x()/y()} — mixing those up is what previously anchored every
 * selection near the viewport's top-left and made panning fly off.
 */
public final class ChunkLeapScreen extends UiScreen {
    private static final int PANEL_BORDER = SkillGuiTokens.BORDER_PRIMARY;
    private static final int BORDER_DIM = SkillGuiTokens.DIVIDER_INNER;
    private static final int PANEL = SkillGuiTokens.SURFACE_PANEL;
    private static final int INSET = SkillGuiTokens.SURFACE_ROW;
    private static final int TEXT = SkillGuiTokens.TEXT_PRIMARY;
    private static final int DIM = SkillGuiTokens.TEXT_SECONDARY;
    private static final int MUTED = SkillGuiTokens.TEXT_MUTED;
    private static final int ACCENT = SkillGuiTokens.ACCENT_TELEPORT;
    private static final int GOOD = SkillGuiTokens.SEMANTIC_OK;
    private static final int DANGER = SkillGuiTokens.SEMANTIC_DANGER;
    private static final int FOOTER_H = 28;
    private static final int CONTROL_H = 16;
    private static final double DRAG_THRESHOLD_SQUARED = 9.0;
    /** How much closer than the full region view the player may zoom in. */
    private static final double ZOOM_IN_FACTOR = 8.0;
    /** Coverage kept in reserve so a re-anchor is not triggered by the last visible row/column. */
    private static final int ANCHOR_MARGIN_CHUNKS = 16;

    private enum Page {
        BLOCKS,
        ENTITIES
    }

    private final ChunkMapSelection selection = new ChunkMapSelection();
    private final ChunkMapViewClient viewClient = new ChunkMapViewClient();
    /** Remembered view centre per dimension, so switching pages and back loses nothing. */
    private final Map<String, double[]> centerByDimension = new HashMap<>();
    private ChunkMapTexture mapTexture;
    private ChunkMapRenderer renderer;
    private List<ResourceKey<Level>> dimensions = new ArrayList<>();
    private int dimensionIndex;
    private ResourceKey<Level> dimension = ChunkMapViewClient.playerDimension();

    private Page page = Page.BLOCKS;
    /** When true, a plain click places B; Ctrl gestures still edit A. */
    private boolean placingTarget;
    private int panButton = -1;
    private double panChunkX;
    private double panChunkZ;
    private double zoom = 1.0;
    private BlockGesture blockGesture;
    private Component statusMessage = Component.empty();
    private int statusColor = MUTED;
    private UUID pendingOpId;
    private UUID pendingTeleportId;
    private Confirmation confirmation;
    private long confirmationUntil;
    private long teleportDeadline;

    private record Confirmation(Page page, ChunkMapSelection.Source source, ChunkMapSelection.Anchor anchor,
                                boolean movePlayers, ChunkMapSelection.EntityDraft entity, boolean alignDirection) {
    }
    private final OperationGuideOverlay operationGuide = new OperationGuideOverlay();

    private final Map<String, Rect> buttonRects = new HashMap<>();
    private Rect executeRect;
    private Workspace workspace;

    /** Independent block-coordinate entries; pressing Enter in either moves the map centre. */
    private EditBox coordinateXBox;
    private EditBox coordinateZBox;
    private boolean coordinateBoxesVisible;
    /** Remembered per dimension so the loading banner can show that page's own progress. */
    /** Last chunk we asked the server about, so hover does not spam inspect requests. */
    private long inspectedChunk = Long.MIN_VALUE;
    private long lastInspectRequestMs;
    /** Chunk currently under the cursor, used for the inspection readout. */
    private long hoveredChunk = Long.MIN_VALUE;
    /** Latest cursor position, so a key action can resolve the exact block under it. */
    private double lastMouseX = Double.NaN;
    private double lastMouseY = Double.NaN;
    private final ChunkMapClientState.Listener dataListener = this::onDataChanged;

    public ChunkLeapScreen() {
        super(Component.translatable("skill.academy.chunk_leap"), AcademyGuiFont.get());
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onInit() {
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
        // Closing the map must not leave the server streaming terrain or the camera detached.
        if (ChunkLeapGodView.isActive() || ChunkLeapGodViewClient.isReady()) {
            ChunkLeapGodViewClient.reset();
            if (dimension != null) {
                MisakaNetworkClient.send(new ChunkLeapPackets.GodViewRequestPacket(
                        dimension.identifier().toString(), 0, 0, false));
            }
        }
        ChunkMapClientState.removeListener(dataListener);
        if (dimension != null) viewClient.release(dimension);
        if (mapTexture != null) {
            mapTexture.close();
            mapTexture = null;
        }
    }

    /** Dimensions known to the connection, current one first in cycle order. */
    private List<ResourceKey<Level>> discoverDimensions() {
        var connection = minecraft.getConnection();
        var result = new ArrayList<ResourceKey<Level>>();
        if (connection != null && connection.levels() != null) {
            result.addAll(connection.levels());
        }
        if (result.isEmpty() && minecraft.level != null) {
            result.add(minecraft.level.dimension());
        }
        result.sort((a, b) -> a.identifier().toString().compareTo(b.identifier().toString()));
        return result;
    }

    // ---------------------------------------------------------------- data

    private void onDataChanged() {
        for (var result : ChunkMapClientState.drainSwapResults()) {
            if (!result.opId().equals(pendingOpId)) continue;
            if (result.success()) {
                flash("chunk_leap.status.swapped", GOOD);
                viewClient.invalidate();
                // Swapped tiles were dropped from the cache; rebuild the visible window.
                renderer.resyncAll(dimension);
            } else {
                flash(result.reasonKey(), DANGER);
            }
            // The operation is over either way: drop the gate and stop attributing later dimension
            // changes to chunk leap, so an unrelated portal trip shows the vanilla screen.
            pendingOpId = null;
            ChunkLeapTransition.clearPossibleTransition();
        }
        for (var result : ChunkMapClientState.drainTeleportResults()) {
            if (result.opId() != null) {
                if (!result.opId().equals(pendingTeleportId)) continue;
                pendingTeleportId = null;
                ChunkLeapTransition.clearPossibleTransition();
            }
            flash(result.success() ? "chunk_leap.status.teleported" : result.reasonKey(),
                    result.success() ? GOOD : DANGER);
        }
    }

    /**
     * Reads the independent X/Z fields and recentres the map on that block position.
     *
     * <p>Typing coordinates is the only practical way to reach a far-off location: the map only loads
     * a bounded region around whatever it is centred on, so dragging there would take a very long time.
     * Empty fields deliberately mean zero, so either axis can be entered on its own.
     */
    private void submitCoordinates() {
        try {
            var x = coordinateValue(coordinateXBox == null ? null : coordinateXBox.getValue());
            var z = coordinateValue(coordinateZBox == null ? null : coordinateZBox.getValue());
            panChunkX = x >> 4;
            panChunkZ = z >> 4;
            // A new centre is a new region; re-anchor and refetch around it.
            zoom = minZoom();
            syncAnchor();
            flash("chunk_leap.status.moved", MUTED);
            clearCoordinateFocus();
        } catch (RuntimeException bad) {
            flash("chunk_leap.coord.invalid", DANGER);
        }
    }

    /** Parses one axis; a missing value is the explicitly documented zero default. */
    static int coordinateValue(String value) {
        if (value == null || value.isBlank()) return 0;
        return Integer.parseInt(value.strip());
    }

    private EditBox createCoordinateBox(String hintKey) {
        var box = new EditBox(font, 0, 0, 1, 11, Component.translatable(hintKey));
        box.setHint(Component.literal("0"));
        box.visible = false;
        box.setMaxLength(12);
        box.setBordered(false);
        box.setTextColor(TEXT);
        addRenderableWidget(box);
        return box;
    }

    private void jumpToPlayer(boolean ownDimensionOnly) {
        if (ownDimensionOnly && minecraft.player != null
                && !minecraft.player.level().dimension().equals(dimension)) {
            switchDimension(minecraft.player.level().dimension());
            return;
        }
        if (minecraft.player != null && minecraft.player.level().dimension().equals(dimension)) {
            panChunkX = minecraft.player.chunkPosition().x();
            panChunkZ = minecraft.player.chunkPosition().z();
        } else {
            var remembered = centerByDimension.get(dimension.identifier().toString());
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

    /** Switches the viewed dimension page, remembering the current centre. */
    private void switchDimension(ResourceKey<Level> next) {
        if (next == null || next.equals(dimension)) return;
        cancelMapGesture();
        centerByDimension.put(dimension.identifier().toString(), new double[]{panChunkX, panChunkZ});
        dimension = next;
        dimensionIndex = dimensions.indexOf(next);
        viewClient.newEpoch();
        ChunkMapClientState.beginView(dimension, viewClient.epoch());
        jumpToPlayer(false);
        // Clear the raster even if the window did not move: the two dimensions share one texture, so
        // without this the previous dimension's pixels stay visible in every chunk the new one has not
        // reported yet — including void chunks, which report no blocks at all.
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
        renderer.resyncAll(dimension);
        viewClient.invalidate();
    }

    // ---------------------------------------------------------------- geometry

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

    private Workspace createWorkspace() {
        var inset = Math.clamp(Math.min(width, height) / 32, 4, 14);
        var frame = new Rect(inset, inset, width - 2 * inset, height - 2 * inset);
        var pad = height < 200 ? 4 : 6;
        var guideWidth = (width >= 350 ? font.width(Component.translatable("screen.academy.operation_guide"))
                : font.width("?")) + 16;
        var titleLeft = frame.x() + 12;
        var titleRight = titleLeft + font.width(title) + 8;
        var tabsWidth = Math.max(font.width(Component.translatable("chunk_leap.page.blocks")),
                font.width(Component.translatable("chunk_leap.page.entities"))) * 2 + 16;
        var tabsLeft = (width - tabsWidth) / 2;
        var pickerRight = frame.right() - guideWidth - 2;
        var pickerWidth = Math.min(142, Math.max(92, frame.width() / 4));
        var pickerMinLeft = tabsLeft + tabsWidth + 4;
        var compactHeader = tabsLeft < titleRight || pickerRight - pickerMinLeft < 78;
        var titleY = SkillTypography.centerY(frame.y() + 5, CONTROL_H, font);
        var tabs = new Rect(tabsLeft, frame.y() + (compactHeader ? 22 : 5), tabsWidth, CONTROL_H);
        var compactPickerFloor = Math.min(titleRight, Math.max(titleLeft + 44, pickerRight - pickerWidth));
        var pickerLeft = Math.max(compactHeader ? compactPickerFloor : pickerMinLeft, pickerRight - pickerWidth);
        var picker = new Rect(pickerLeft, frame.y() + 5, Math.max(0, pickerRight - pickerLeft), CONTROL_H);
        var titleLimitRight = compactHeader ? Math.min(picker.x(), pickerRight) - 6 : tabs.x() - 6;
        var titleBounds = new Rect(titleLeft, frame.y() + 5, Math.max(0, titleLimitRight - titleLeft), CONTROL_H);
        var headerBottom = frame.y() + (compactHeader ? 41 : 26);
        var footer = new Rect(frame.x(), frame.bottom() - FOOTER_H, frame.width(), FOOTER_H);
        var sideWidth = Math.min(frame.width() - 92, Math.clamp(frame.width() * 31 / 100, 139, 300));
        var divider = frame.right() - sideWidth;
        var tools = new Rect(frame.x() + pad, headerBottom + 1, divider - frame.x() - 2 * pad, 22);
        var map = new Rect(tools.x(), tools.bottom(), tools.width(), Math.max(1, footer.y() - pad - tools.bottom()));
        var summary = new Rect(divider + pad, headerBottom + pad + 2, sideWidth - 2 * pad,
                Math.max(0, footer.y() - headerBottom - 2 * pad - 2));
        return new Workspace(frame, titleBounds, tabs, picker, titleY, headerBottom, tools, map, summary, footer);
    }

    /**
     * Chunks per axis this client is willing to load, which bounds how much the map may show.
     */
    private static int loadableChunksPerAxis() {
        return Math.max(4, Math.min(ChunkMapViewClient.MAX_REQUEST_SIDE,
                ChunkLeapClientConfig.viewRadiusChunks() * 2));
    }

    /**
     * The zoom at which the loadable region exactly fills the viewport — the widest useful view.
     *
     * <p>This is the floor, and it is also the entry zoom. Zooming out further would only reveal
     * terrain the client never requests, so the map would look mostly empty; the honest limit is "as
     * much as we are willing to load". Zooming in from here trades area for detail.
     */
    private double minZoom() {
        var map = workspace.map();
        var largestSide = Math.max(map.width(), map.height());
        // Inset by a chunk border: the viewport should sit inside loaded terrain, never on its edge,
        // so the player never sees a placeholder strip at the screen border.
        var usable = Math.max(4, loadableChunksPerAxis() - 2) * 16.0;
        return Math.max(0.05, largestSide / usable);
    }

    /** Ceiling: {@link #ZOOM_IN_FACTOR} times closer than the full-region view. */
    private double maxZoom() {
        return minZoom() * ZOOM_IN_FACTOR;
    }

    /** Clamps zoom into the range the current window and load budget can actually support. */
    private double clampZoom(double value) {
        return Math.clamp(value, minZoom(), maxZoom());
    }

    /**
     * Block X under a screen coordinate: the exact inverse of the renderer's chunk projection.
     *
     * <p>{@code chunkSize} is pixels per CHUNK, so a pixel offset converts to blocks by multiplying by
     * {@code 16 / chunkSize} (blocks per pixel). The reciprocal form agrees only at exactly 1× zoom, which
     * makes the mistake invisible in the default view; the test sweeps several zoom levels for that reason.
     */
    private int blockXAt(double mouseX) {
        var g = geometry();
        return (int) Math.floor(g.centerChunkX() * 16.0
                + (mouseX - g.left() - g.width() / 2.0) * 16.0 / g.chunkSize());
    }

    /** Block Z under a screen coordinate; see {@link #blockXAt(double)} for the factor derivation. */
    private int blockZAt(double mouseY) {
        var g = geometry();
        return (int) Math.floor(g.centerChunkZ() * 16.0
                + (mouseY - g.top() - g.height() / 2.0) * 16.0 / g.chunkSize());
    }
    private ChunkMapRenderer.Geometry geometry() {
        var map = workspace.map();
        return new ChunkMapRenderer.Geometry(map.x(), map.y(), map.width(), map.height(), panChunkX, panChunkZ, zoom);
    }

    /** Chunk coordinates under a screen point. */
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

    // ---------------------------------------------------------------- render

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // God view replaces the whole map: the detached camera renders real terrain behind this screen, so
        // only a small hint bar is drawn. The screen stays open to keep receiving the C and Esc keys.
        if (pendingTeleportId != null && net.minecraft.util.Util.getMillis() >= teleportDeadline) {
            pendingTeleportId = null;
            ChunkLeapTransition.clearPossibleTransition();
            flash("chunk_leap.status.teleport_timeout", DANGER);
        }
        if (ChunkLeapGodView.isActive()) {
            operationGuide.reset();
            renderGodViewOverlay(graphics);
            return;
        }
        // Drive the view request each frame; the client throttles internally.
        // A resize moves the zoom floor, so re-clamp before using it this frame.
        zoom = clampZoom(zoom);
        if (dimension != null) {
            viewClient.tick(dimension, visibleRegion(), ChunkLeapClientConfig.active().isAutoLoadMap());
        }
        if (mapTexture != null) {
            renderer.applyTilePatches(dimension);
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
            if (page == Page.BLOCKS) renderBlockSelection(graphics, g, mouseX, mouseY);
            if (ChunkLeapClientConfig.showEntities() || page == Page.ENTITIES) {
                var hovered = hoveredEntityId(mouseX, mouseY);
                renderer.renderMarkers(graphics, g, dimension, page == Page.ENTITIES ? selectedEntityId() : -1, hovered,
                        minecraft.player == null ? null : minecraft.player.getUUID());
            }
        }
        updateHoverInspection(g, mouseX, mouseY);
        renderCompass(graphics, g);
        border(graphics, g.left(), g.top(), g.width(), g.height(), BORDER_DIM);

        renderSidePanel(graphics, mouseX, mouseY);
        if (coordinateBoxesVisible && coordinateXBox != null && coordinateZBox != null) {
            coordinateXBox.extractRenderState(graphics, mouseX, mouseY, partialTick);
            coordinateZBox.extractRenderState(graphics, mouseX, mouseY, partialTick);
        }
        renderFooter(graphics, mouseX, mouseY);
        if (hasConfirmation()) {
            operationGuide.reset();
        } else {
            operationGuide.render(graphics, font, mouseX, mouseY, workspace.frame().right(), workspace.titleY(),
                    Component.translatable(page == Page.BLOCKS ? "chunk_leap.guide.blocks" : "chunk_leap.guide.entities"));
        }
        if (statusFrames > 0) statusFrames--;
        renderEntityTooltip(graphics, mouseX, mouseY);
    }

    private int statusFrames;

    private void renderBlockSelection(GuiGraphicsExtractor graphics, ChunkMapRenderer.Geometry g,
                                      int mouseX, int mouseY) {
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
                && workspace.map().contains(mouseX, mouseY)) {
            var previewAnchor = targetAnchorAt(mouseX, mouseY);
            if (!previewAnchor.equals(anchor)) renderer.renderTargetPreview(graphics, g, previewAnchor.place(shape).chunks());
        }
        var sourceLabel = renderRegionLabel(graphics, g, source, false, null);
        renderRegionLabel(graphics, g, targetChunks, true, sourceLabel);
    }

    private Rect renderRegionLabel(GuiGraphicsExtractor graphics, ChunkMapRenderer.Geometry g,
                                   Set<ChunkPos> chunks, boolean target, Rect avoid) {
        var visible = chunks.stream().filter(chunk -> chunk.x() >= g.minVisibleChunkX()
                        && chunk.x() <= g.maxVisibleChunkX() && chunk.z() >= g.minVisibleChunkZ()
                        && chunk.z() <= g.maxVisibleChunkZ())
                .min(java.util.Comparator.comparingInt(ChunkPos::z).thenComparingInt(ChunkPos::x)).orElse(null);
        if (visible == null || g.height() < 16) return null;
        var label = Component.translatable(target ? "chunk_leap.region.b" : "chunk_leap.region.a");
        var w = font.width(label) + 6;
        if (w + 4 >= g.width()) return null;
        var x = Math.clamp((int) g.screenX(visible.x()), g.left() + 2, g.right() - w - 2);
        var y = Math.clamp((int) g.screenZ(visible.z()) - 14, g.top() + 2, g.bottom() - 14);
        if (avoid != null && x < avoid.right() && x + w > avoid.x() && y < avoid.bottom() && y + 12 > avoid.y()) {
            y = Math.clamp(avoid.bottom() + 2, g.top() + 2, g.bottom() - 14);
        }
        var rect = new Rect(x, y, w, 12);
        fill(graphics, rect, 0xCF151C20);
        graphics.text(font, label, x + 3, y + 2, target ? ACCENT : TEXT, false);
        return rect;
    }

    private ChunkMapSelection.Anchor targetAnchorAt(double mouseX, double mouseY) {
        return new ChunkMapSelection.Anchor(dimension, chunkAt(mouseX, mouseY));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // In the god view the real world IS the content, so no blur or dimming is applied: the player must
        // see the terrain exactly as the game draws it, not through a tinted overlay.
        if (ChunkLeapGodView.isActive()) return;
        extractBlurredBackground(graphics);
        extractTransparentBackground(graphics);
    }

    private void renderHeader(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        var frame = workspace.frame();
        SkillChromeDraw.drawTerminalFrame(graphics, frame.x(), frame.y(), frame.width(), frame.height());
        SkillChromeDraw.drawTitleAccentTick(graphics, frame.x() + 6, frame.y() + 8, 10, ACCENT);
        graphics.fill(frame.x() + 8, workspace.headerBottom(), frame.right() - 8, workspace.headerBottom() + 1, SkillGuiTokens.DIVIDER_STRONG);
        var divider = (workspace.map().right() + workspace.summary().x()) / 2;
        graphics.fill(divider, workspace.headerBottom() + 2, divider + 1, workspace.footer().y() - 1, BORDER_DIM);
        var titleBounds = workspace.titleBounds();
        SkillTypography.drawLabel(graphics, font, title, titleBounds.x(), titleBounds.y(),
                titleBounds.width(), titleBounds.height(), TEXT, mouseX, mouseY);

        var tabs = workspace.tabs();
        var half = tabs.width() / 2;
        control(graphics, "page_blocks", new Rect(tabs.x(), tabs.y(), half, tabs.height()),
                Component.translatable("chunk_leap.page.blocks"), page == Page.BLOCKS, mouseX, mouseY);
        control(graphics, "page_entities", new Rect(tabs.x() + half, tabs.y(), half, tabs.height()),
                Component.translatable("chunk_leap.page.entities"), page == Page.ENTITIES, mouseX, mouseY);

        var picker = workspace.dimensionPicker();
        if (picker.width() < 32) return;
        control(graphics, "dim_prev", new Rect(picker.x(), picker.y(), 12, picker.height()),
                Component.literal("‹"), false, mouseX, mouseY);
        control(graphics, "dim_next", new Rect(picker.right() - 12, picker.y(), 12, picker.height()),
                Component.literal("›"), false, mouseX, mouseY);
        var name = dimensionName(dimension);
        var view = Component.translatable("chunk_leap.view.dimension", name);
        var textWidth = picker.width() - 28;
        centered(graphics, font.width(view) <= textWidth ? view : name, picker.x() + 14,
                workspace.titleY(), textWidth, DIM);
    }

    private void renderMapTools(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        var tools = workspace.tools();
        var y = SkillTypography.centerY(tools.y() + 3, CONTROL_H, font);
        var label = page == Page.BLOCKS
                ? (placingTarget ? "chunk_leap.tool.place_b" : "chunk_leap.tool.select_a")
                : (selection.entity().source() == null ? "chunk_leap.tool.select_entity" : "chunk_leap.tool.place_entity");
        var reselect = Component.translatable("chunk_leap.entity.reselect");
        var showReselect = page == Page.ENTITIES && selection.entity().source() != null;
        var showSelfBtn = tools.width() >= 180;
        var selfW = showSelfBtn ? 18 : 0;
        var primaryControlsW = page == Page.BLOCKS ? 38 : showReselect
                ? Math.min(font.width(reselect) + 8, tools.width() / 2) : 0;
        var controlsWidth = primaryControlsW + (showSelfBtn ? selfW + 3 : 0);
        var available = tools.width() - controlsWidth - 4;
        var current = Component.translatable(label);
        var hint = Component.translatable("chunk_leap.tool.coordinates", current);
        fitText(graphics, font.width(hint) <= available ? hint : current, tools.x(), y, available, DIM);
        int cursorRight = tools.right();
        if (showSelfBtn) {
            cursorRight -= selfW;
            var selfRect = new Rect(cursorRight, tools.y() + 3, selfW, CONTROL_H);
            control(graphics, "jump_self", selfRect, Component.literal("⌖"), false, mouseX, mouseY);
            if (selfRect.contains(mouseX, mouseY)) {
                graphics.setTooltipForNextFrame(font, Component.translatable("chunk_leap.status.moved"), mouseX, mouseY);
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

    private void control(GuiGraphicsExtractor graphics, String id, Rect rect, Component label,
                         boolean active, int mouseX, int mouseY) {
        buttonRects.put(id, rect);
        var hover = rect.contains(mouseX, mouseY);
        SkillChromeDraw.drawPlaneControl(graphics, rect.x(), rect.y(), rect.width(), rect.height(),
                true, active, hover, false, ACCENT);
        centered(graphics, label, rect.x() + 2, SkillTypography.centerY(rect.y(), rect.height(), font),
                rect.width() - 4, active || hover ? TEXT : DIM);
    }

    private void centered(GuiGraphicsExtractor graphics, Component label, int x, int y, int available, int color) {
        fitText(graphics, label, x + Math.max(0, (available - font.width(label)) / 2), y, available, color);
    }

    private void fitText(GuiGraphicsExtractor graphics, Component label, int x, int y, int available, int color) {
        if (available <= 0) return;
        if (font.width(label) <= available) {
            graphics.text(font, label, x, y, color, false);
        } else {
            var ellipsisWidth = font.width("…");
            if (available < ellipsisWidth) return;
            var shortened = font.plainSubstrByWidth(label.getString(), available - ellipsisWidth);
            graphics.text(font, shortened + "…", x, y, color, false);
        }
    }

    private static void fill(GuiGraphicsExtractor graphics, Rect rect, int color) {
        graphics.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), color);
    }

    private static Component dimensionName(ResourceKey<Level> dimension) {
        if (dimension.equals(Level.OVERWORLD)) return Component.translatable("chunk_leap.view.overworld");
        if (dimension.equals(Level.NETHER)) return Component.translatable("chunk_leap.view.nether");
        if (dimension.equals(Level.END)) return Component.translatable("chunk_leap.view.end");
        return Component.literal(dimension.identifier().toString());
    }

    private void renderCompass(GuiGraphicsExtractor graphics, ChunkMapRenderer.Geometry g) {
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

    /**
     * Requests a report for the chunk under the cursor, at most one per hovered chunk and rate-limited.
     *
     * <p>Hover-to-inspect is what lets the player judge a target before committing: the raster gives
     * colours, but only the server can say which blocks and biome are actually there. Requests are keyed
     * by chunk so moving within one chunk does not re-ask, and results are cached client-side.
     */
    private void updateHoverInspection(ChunkMapRenderer.Geometry g, int mouseX, int mouseY) {
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        if (dimension == null || !inside(mouseX, mouseY, g.left(), g.top(), g.width(), g.height())) {
            hoveredChunk = Long.MIN_VALUE;
            return;
        }
        var chunk = chunkAt(mouseX, mouseY);
        var key = ChunkPos.pack(chunk.x(), chunk.z());
        hoveredChunk = key;
        if (key == inspectedChunk) return;
        var dimensionId = dimension.identifier().toString();
        if (ChunkMapClientState.inspection(dimensionId, chunk.x(), chunk.z()) != null) {
            inspectedChunk = key;
            return;
        }
        var now = System.currentTimeMillis();
        if (now - lastInspectRequestMs < 250L) return;
        lastInspectRequestMs = now;
        inspectedChunk = key;
        MisakaNetworkClient.send(new ChunkLeapPackets.InspectRequestPacket(
                dimensionId, chunk.x(), chunk.z()));
    }

    /** Renders the inspection readout for the hovered chunk, if one has arrived. */
    private void renderInspection(GuiGraphicsExtractor graphics, int x, int y) {
        if (hoveredChunk == Long.MIN_VALUE || dimension == null) return;
        var chunk = net.minecraft.world.level.ChunkPos.unpack(hoveredChunk);
        var report = ChunkMapClientState.inspection(
                dimension.identifier().toString(), chunk.x(), chunk.z());
        graphics.text(font, Component.translatable("chunk_leap.inspect.title"), x, y, DIM);
        y += 10;
        graphics.text(font, Component.translatable("chunk_leap.inspect.chunk", chunk.x(), chunk.z()),
                x, y, ACCENT);
        y += 10;
        if (report == null) {
            graphics.text(font, Component.translatable("chunk_leap.inspect.pending"), x, y, MUTED);
            return;
        }
        if (!report.loaded()) {
            graphics.text(font, Component.translatable("chunk_leap.inspect.unloaded"), x, y, MUTED);
            return;
        }
        var surface = Component.translatable("chunk_leap.inspect.surface",
                shortId(report.surfaceBlock()), report.surfaceY());
        graphics.text(font, surface, x, y, TEXT);
        y += 10;
        if (!report.biome().isEmpty()) {
            graphics.text(font, Component.translatable("chunk_leap.inspect.biome", shortId(report.biome())),
                    x, y, TEXT);
            y += 10;
        }
        graphics.text(font, Component.translatable("chunk_leap.inspect.entities", report.entityCount()),
                x, y, TEXT);
        y += 11;
        for (var entry : report.palette()) {
            graphics.text(font, Component.literal("· " + shortId(entry.blockId()) + " ×" + entry.count()),
                    x, y, MUTED);
            y += 9;
        }
    }

    /** Trims a namespaced id to its path, which is all that fits in the panel. */
    private static String shortId(String id) {
        var colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }
    private void renderSidePanel(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        var rail = workspace.summary();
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
        var map = ChunkMapClientState.map(dimension.identifier().toString());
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
        if (cursor + font.lineHeight <= rail.bottom()) {
            graphics.enableScissor(x, cursor, rail.right(), rail.bottom());
            renderInspection(graphics, x, cursor);
            graphics.disableScissor();
        }
    }

    private void renderCoordinateField(GuiGraphicsExtractor graphics, String axis, Rect rect, EditBox box) {
        SkillChromeDraw.drawUnderlineInput(graphics, rect.x(), rect.y(), rect.width(), rect.height(), box.isFocused(), false, ACCENT);
        int textY = SkillTypography.centerY(rect.y(), rect.height(), font);
        graphics.text(font, axis, rect.x() + 4, textY, DIM, false);
        box.setX(rect.x() + 14);
        box.setY(textY);
        box.setWidth(rect.width() - 16);
    }

    private void renderRegionRow(GuiGraphicsExtractor graphics, Rect row, ChunkLeapSelection shape,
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

    private void renderSummaryRow(GuiGraphicsExtractor graphics, Rect row, Component label, Component value,
                                  Component detail, boolean target, boolean hover) {
        fill(graphics, row, hover ? 0x28FFFFFF : INSET);
        if (target) graphics.fill(row.x(), row.y(), row.x() + 1, row.bottom(), ACCENT);
        var x = row.x() + 5;
        var valueX = x + font.width(label) + 6;
        var remaining = row.right() - valueX - 4;
        var singleLine = detail == null || font.width(value) + 7 + font.width(detail) <= remaining;
        var textY = row.y() + (singleLine ? 8 : 3);
        graphics.text(font, label, x, textY, target ? ACCENT : TEXT, false);
        fitText(graphics, value, valueX, textY, remaining, DIM);
        if (detail != null) {
            var detailX = singleLine ? valueX + font.width(value) + 7 : valueX;
            fitText(graphics, detail, detailX, singleLine ? textY : textY + 10, row.right() - detailX - 4, TEXT);
        }
    }
    private record Validation(boolean valid, Component component) {
    }

    private Validation validationMessage() {
        if (pendingTeleportId != null) return new Validation(false, Component.translatable("chunk_leap.validate.preparing"));
        // A swap already in flight locks the button instead of validating a second selection.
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
        // Only the viewed dimension has tile data on this client, so coverage is gated per side and only
        // for the page currently shown. The server load-checks both sides before committing anyway.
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

    private ChunkLeapSelection sourceShape() {
        return ChunkMapSelection.wireShape(selection.source());
    }

    private ChunkLeapSelection targetShape(ChunkLeapSelection source) {
        var anchor = selection.target();
        return anchor == null ? null : anchor.place(source);
    }

    private void renderFooter(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        var footer = workspace.footer();
        var confirming = hasConfirmation();
        var label = Component.translatable(confirming ? "chunk_leap.action.confirm" :
                page == Page.BLOCKS ? "chunk_leap.action.swap" : "chunk_leap.action.teleport");
        var actionWidth = Math.min(footer.width() / 2, Math.max(64, font.width(label) + 12));
        var action = new Rect(footer.right() - actionWidth - 6, footer.y() + 5, actionWidth, 18);
        executeRect = action;
        var validation = validationMessage();
        var hover = action.contains(mouseX, mouseY);
        graphics.fill(footer.x() + 8, footer.y(), footer.right() - 8, footer.y() + 1, BORDER_DIM);
        SkillChromeDraw.drawPlaneControl(graphics, action.x(), action.y(), action.width(), action.height(),
                validation.valid(), false, validation.valid() && hover, true, ACCENT);
        centered(graphics, label, action.x() + 3, SkillTypography.centerY(action.y(), action.height(), font),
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
        var inline = !confirming && font.width(status) + font.width(info) + 18 <= available;
        var textY = footer.y() + (inline ? 10 : 5);
        fitText(graphics, status, x, textY, available, color);
        if (confirming) {
            fitText(graphics, Component.translatable("chunk_leap.confirm.keys"), x, textY + 10, available, DIM);
        } else {
            var costX = inline ? x + font.width(status) + 12 : x;
            if (inline) graphics.fill(costX - 6, textY + 1, costX - 5, textY + 8, BORDER_DIM);
            fitText(graphics, info, costX, inline ? textY : textY + 10, available - (costX - x), DIM);
        }
    }

    private static void border(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int color) {
        SkillChromeDraw.strokeRectExact(graphics, x, y, w, h, color);
    }

    private static boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        var mouseX = event.x();
        var mouseY = event.y();

        // In the god view the map is not on screen, so clicks must not act on it.
        if (ChunkLeapGodView.isActive()) {
            return true;
        }

        var execute = event.button() == 0 && executeRect != null && executeRect.contains(mouseX, mouseY);
        if (execute) {
            clearCoordinateFocus();
            requestExecution();
            return true;
        }
        if (blockGesture != null || panButton != -1) return true;

        // Native EditBox input only works when the click itself reaches the box; setting the focus flag
        // without forwarding the click leaves the caret/input handler uninitialised.
        if (event.button() == 0 && (focusCoordinateBox(event, doubleClick, coordinateXBox)
                || focusCoordinateBox(event, doubleClick, coordinateZBox))) {
            return true;
        }
        clearCoordinateFocus();

        // Header controls first.
        for (var entry : buttonRects.entrySet()) {
            var r = entry.getValue();
            if (!r.contains(mouseX, mouseY)) continue;
            if (event.button() != 0) return true;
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
            if (event.button() == 0 && page == Page.BLOCKS && event.hasControlDown()) {
                // Ctrl+Shift must get here before the Shift-only pan binding.
                beginBlockGesture(mouseX, mouseY, event.hasShiftDown()
                        ? ChunkMapSelection.SourceGesture.SUBTRACT : ChunkMapSelection.SourceGesture.CONTROL);
            } else if (event.button() == 1 || event.button() == 2 || event.button() == 0 && event.hasShiftDown()) {
                panButton = event.button();
            } else if (event.button() == 0) {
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

    private void focusRegion(ChunkLeapSelection shape) {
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

    private void beginBlockGesture(double x, double y, ChunkMapSelection.SourceGesture mode) {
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
        private final ChunkMapSelection.SourceGesture sourceEdit;
        private final int limit;
        private ChunkMapSelection.Candidate candidate;
        private ChunkPos endpoint;
        private boolean dragged;

        private BlockGesture(ChunkMapSelection.Source original, ResourceKey<Level> dimension, ChunkPos anchor,
                             double startX, double startY, ChunkMapSelection.SourceGesture sourceEdit, int limit) {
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

    private boolean focusCoordinateBox(MouseButtonEvent event, boolean doubleClick, EditBox box) {
        if (!coordinateBoxesVisible || box == null || !box.isMouseOver(event.x(), event.y())) return false;
        setCoordinateFocus(box);
        box.mouseClicked(event, doubleClick);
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

    /**
     * Drag handling. The framework passes per-frame deltas as {@code dx/dy} and the current cursor in
     * {@code event.x()/y()}; the previous build treated the deltas as coordinates, which pinned the
     * selection's moving corner near the viewport top-left and wrecked panning.
     */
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
        if (event.button() == 0 && blockGesture != null) {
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
        if (event.button() == 0 && blockGesture != null) {
            var gesture = blockGesture;
            updateBlockGesture(gesture, event);
            blockGesture = null;
            if (gesture.candidate != null) {
                applySourceGesture(gesture);
            } else {
                var g = geometry();
                if (!gesture.dragged && inside(event.x(), event.y(), g.left(), g.top(), g.width(), g.height())
                        && selection.setTarget(targetAnchorAt(event.x(), event.y()))) {
                    flash("chunk_leap.status.target_set", MUTED);
                }
            }
            return true;
        }
        return super.mouseReleased(event);
    }

    private void applySourceGesture(BlockGesture gesture) {
        var candidate = gesture.candidate;
        if (!candidate.valid()) {
            flash(rejectionMessage(candidate.rejection(), gesture.limit), DANGER);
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
        // In the god view the wheel changes camera height: from overhead, distance is the zoom control.
        if (ChunkLeapGodView.isActive()) {
            if (scrollY != 0) {
                // Scroll up means closer, matching the map view: lower the camera to see more detail.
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
        // Zoom about the cursor so the chunk under the pointer stays put.
        var before = chunkAt(mouseX, mouseY);
        zoom = clampZoom(zoom * factor);
        var after = chunkAt(mouseX, mouseY);
        panChunkX += before.x() - after.x();
        panChunkZ += before.z() - after.z();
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
        // While typing, input belongs to the focused axis. Enter submits both values, Tab switches axes,
        // and Escape leaves coordinate entry without closing the screen.
        if (coordinateInputFocused()) {
            if (event.key() == InputConstants.KEY_ESCAPE) {
                clearCoordinateFocus();
                return true;
            }
            if (event.key() == InputConstants.KEY_TAB) {
                setCoordinateFocus(coordinateXBox.isFocused() ? coordinateZBox : coordinateXBox);
                return true;
            }
            if (event.key() == InputConstants.KEY_RETURN
                    || event.key() == InputConstants.KEY_NUMPADENTER) {
                submitCoordinates();
                return true;
            }
            return super.keyPressed(event);
        }
        // WASD pans whichever view is showing. Handled after the text fields so screen shortcuts can never
        // steal keys from an active editor.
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
                if (minecraft.player != null) {
                    panChunkX = minecraft.player.chunkPosition().x();
                    panChunkZ = minecraft.player.chunkPosition().z();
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
                // Escape unwinds one layer at a time: the god view, then an armed confirmation, then the map.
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

    // ---------------------------------------------------------------- actions

    private Confirmation fingerprint() {
        if (page == Page.BLOCKS) {
            return new Confirmation(page, selection.source(), selection.target(), ChunkLeapClientConfig.movePlayers(), null, false);
        }
        var draft = selection.entity();
        var align = draft.source() != null && draft.source().structure() != null
                && (InputConstants.isKeyDown(minecraft.getWindow(), InputConstants.KEY_LSHIFT)
                || InputConstants.isKeyDown(minecraft.getWindow(), InputConstants.KEY_RSHIFT));
        return new Confirmation(page, null, null, false, draft, align);
    }

    private boolean hasConfirmation() {
        if (confirmation != null && (net.minecraft.util.Util.getMillis() >= confirmationUntil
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
            confirmationUntil = net.minecraft.util.Util.getMillis() + 10_000;
            operationGuide.reset();
            return;
        }
        cancelConfirmation();
        commit(operation);
    }

    private void commit(Confirmation operation) {
        if (operation.page() == Page.ENTITIES) {
            var source = operation.entity().source();
            var target = operation.entity().target();
            pendingTeleportId = UUID.randomUUID();
            teleportDeadline = net.minecraft.util.Util.getMillis() + 30_000;
            var targetId = target.dimension().identifier().toString();
            var packet = source.structure() == null
                    ? ChunkLeapPackets.EntityTeleportPacket.forEntity(pendingTeleportId, source.uuid(),
                            source.dimension().identifier().toString(), targetId, target.x(), target.z())
                    : ChunkLeapPackets.EntityTeleportPacket.forStructure(pendingTeleportId, source.markerId(), targetId,
                            target.x(), target.z(), source.structure(), operation.alignDirection());
            if (minecraft.player != null && minecraft.player.getUUID().equals(source.uuid())
                    && !source.dimension().equals(target.dimension())) ChunkLeapTransition.markPossibleTransition();
            MisakaNetworkClient.send(packet);
            flash("chunk_leap.status.entity_requested", MUTED);
            return;
        }
        var source = ChunkMapSelection.wireShape(operation.source());
        var target = operation.anchor().place(source);
        if (source == null || target == null) return;
        pendingOpId = UUID.randomUUID();
        // A cross-dimension swap will respawn the local player, so arm the attribution window that
        // lets ChunkLeapTransition substitute its lightweight loading screen for ours only.
        if (minecraft.player != null && !source.dimension().equals(target.dimension())) {
            ChunkLeapTransition.markPossibleTransition();
        }
        MisakaNetworkClient.send(new ChunkLeapPackets.SwapRequestPacket(pendingOpId, source,
                target.dimension(), target.originChunkX(), target.originChunkZ(),
                operation.movePlayers()));
        flash("chunk_leap.status.requested", MUTED);
    }

    /**
     * Entity mode click order: first click picks a marker, later clicks set the destination.
     *
     * <p>The destination is the exact block under the cursor, resolved to that column's real surface by
     * the server. Picking a point on the map therefore means that block, not the chunk it happened to be
     * in — the previous build snapped every destination to a chunk corner.
     */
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
            cancelConfirmation();
            flash("chunk_leap.status.target_set", MUTED);
        }
    }

    /** Entity id of the marker under the cursor, or -1; drives the dot highlight. */
    private int hoveredEntityId(double mouseX, double mouseY) {
        if (renderer == null) return -1;
        var hovered = renderer.hoveredMarker(geometry(), mouseX, mouseY, dimension);
        return hovered == null ? -1 : hovered.entityId();
    }

    /** Localized name of an entity type id, for tooltips and the panel. */
    private Component entityName(int typeId) {
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.byId(typeId);
        return type == null ? Component.literal("?") : type.getDescription();
    }
    /** Draws the localized name of whatever entity dot is under the cursor. */
    private void renderEntityTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (page != Page.ENTITIES || renderer == null || dimension == null) return;
        var hovered = renderer.hoveredMarker(geometry(), mouseX, mouseY, dimension);
        if (hovered == null) return;
        graphics.setTooltipForNextFrame(font, hovered.structure() == null ? entityName(hovered.typeId())
                : Component.translatable("chunk_leap.entity.physical_structure"), mouseX, mouseY);
    }

    private void renderEntityDetails(GuiGraphicsExtractor graphics, Rect rowA, Rect rowB) {
        var draft = selection.entity();
        var source = draft.source();
        var sourceName = source == null ? Component.translatable("chunk_leap.region.none")
                : source.structure() == null ? entityName(source.typeId())
                : Component.translatable("chunk_leap.entity.physical_structure");
        if (rowA.bottom() <= workspace.summary().bottom()) {
            renderSummaryRow(graphics, rowA, Component.translatable("chunk_leap.region.a"), sourceName,
                    source == null ? null : dimensionName(source.dimension()), false, false);
        }
        var target = draft.target();
        var destination = target != null ? dimensionName(target.dimension()) : Component.translatable(source == null
                ? "chunk_leap.region.none" : draft.acceptsDimension(dimension)
                ? "chunk_leap.entity.pick_destination" : "chunk_leap.reason.structure_dimension");
        if (rowB.bottom() <= workspace.summary().bottom()) {
            renderSummaryRow(graphics, rowB, Component.translatable("chunk_leap.region.b"), destination,
                    target == null ? null : Component.literal("X " + target.x() + "  Z " + target.z()), true, false);
        }
    }

    private int selectedEntityId() {
        var source = selection.entity().source();
        if (source == null || !source.dimension().equals(dimension)) return -1;
        for (var marker : ChunkMapClientState.map(dimension.identifier().toString()).markers()) {
            if (source.matches(marker.entityUuid(), marker.structure())) return marker.entityId();
        }
        return -1;
    }
    /**
     * Enters or leaves the god view for the hovered chunk.
     *
     * <p>The god view is the real thing: the server streams the actual chunks around the target and a
     * detached camera looks down at them, so the player sees the terrain as the game renders it. The camera
     * only rises once the server confirms the terrain has arrived, which is why this merely asks and the
     * status packet does the switching.
     */
    private void toggleGodView() {
        if (ChunkLeapGodView.isActive()) {
            exitGodView();
            return;
        }
        if (hoveredChunk == Long.MIN_VALUE) {
            flash("chunk_leap.status.hover_first", DANGER);
            return;
        }
        var chunk = ChunkPos.unpack(hoveredChunk);
        MisakaNetworkClient.send(new ChunkLeapPackets.GodViewRequestPacket(
                dimension.identifier().toString(),
                chunk.getMinBlockX() + 8, chunk.getMinBlockZ() + 8, true));
        flash("chunk_leap.status.god_view_requested", MUTED);
    }

    /** Leaves the god view and tells the server to give the chunk window back. */
    private void exitGodView() {
        ChunkLeapGodViewClient.reset();
        if (dimension != null) {
            MisakaNetworkClient.send(new ChunkLeapPackets.GodViewRequestPacket(
                    dimension.identifier().toString(), 0, 0, false));
        }
        // Terrain was streamed into the client cache, so the map must refetch what it is showing.
        viewClient.invalidate();
        flash("chunk_leap.status.god_view_left", MUTED);
    }

    /** The only UI shown during the god view: a caption saying how to get back. */
    private void renderGodViewOverlay(GuiGraphicsExtractor graphics) {
        var label = Component.translatable("chunk_leap.god_view.caption");
        var padding = 6;
        var boxW = font.width(label) + padding * 2;
        var x = (width - boxW) / 2;
        graphics.fill(x, 6, x + boxW, 6 + 14, 0xA0101014);
        graphics.text(font, label, x + padding, 10, ACCENT);
    }
    /**
     * Pans the active view when a movement key is pressed.
     *
     * <p>WASD rather than drag-only because both views are things the player looks around in, and reaching
     * for the mouse to move becomes tedious over long distances. The map pans in chunk units; the god view
     * moves its camera focus and asks the server for the surface height under the new position.
     *
     * @return true when the key was consumed
     */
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
            // The height above the new terrain is unknown, so ask the server where the surface is there.
            requestGodViewAtCurrentFocus();
            return true;
        }
        if (dimension == null) return true;
        var g = geometry();
        var step = 4.0;
        panChunkX += strafe * step;
        panChunkZ -= forward * step;
        viewClient.invalidate();
        ensureAnchorCoversView();
        return true;
    }

    /** Re-asks the server for the god view at the camera focus, to pick up the new surface height. */
    private void requestGodViewAtCurrentFocus() {
        if (dimension == null) return;
        MisakaNetworkClient.send(new ChunkLeapPackets.GodViewRequestPacket(
                dimension.identifier().toString(),
                (int) Math.floor(ChunkLeapGodView.focusX()),
                (int) Math.floor(ChunkLeapGodView.focusZ()), true));
    }
    /**
     * Sends the player to the map column under the cursor.
     *
     * <p>The client supplies only the column; the server resolves the surface and a safe standing place, so
     * clicking on a cliff or a cave does not put the player inside blocks. Refused while a swap is in flight,
     * since the terrain under the cursor is about to change.
     */
    private void teleportToHovered() {
        if (hoveredChunk == Long.MIN_VALUE) {
            flash("chunk_leap.status.hover_first", DANGER);
            return;
        }
        if (pendingOpId != null) {
            flash("chunk_leap.validate.committing", DANGER);
            return;
        }
        // Aim at the block under the cursor, not the chunk corner, so the landing spot matches the click.
        var targetX = blockXAt(lastMouseX);
        var targetZ = blockZAt(lastMouseY);
        MisakaNetworkClient.send(new ChunkLeapPackets.PlayerTeleportPacket(
                dimension.identifier().toString(), targetX, targetZ));
        flash("chunk_leap.status.teleport_requested", MUTED);
    }

    /**
     * Refetches the map for the current dimension.
     *
     * <p>Terrain can change while off-screen — another player, a swap, or the god view streaming over a
     * cache slot — and the client only learns about it from the server. Dropping this dimension and starting a
     * fresh epoch makes the next request rebuild from real blocks rather than reusing stale tiles.
     */
    private void refreshMapCache() {
        if (dimension == null) return;
        ChunkMapClientState.invalidateDimension(dimension.identifier().toString());
        viewClient.newEpoch();
        ChunkMapClientState.beginView(dimension, viewClient.epoch());
        // Clears the raster too, so no stale pixels survive while the refetch is in flight.
        syncAnchor();
        flash("chunk_leap.status.refreshed", MUTED);
    }
    private void flash(String key, int color) {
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
