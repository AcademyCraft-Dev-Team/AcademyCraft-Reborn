package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.util.Util
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import org.academy.internal.client.gui.chrome.SkillChromeDraw
import org.academy.internal.client.gui.chrome.SkillGuiTokens
import org.academy.internal.client.gui.chrome.SkillTypography
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.resources.sounds.SkillSoundClient
import org.academy.api.client.util.ClientUtil
import org.academy.internal.client.ability.teleport.*
import org.academy.internal.client.gui.AcademyGuiFont
import org.academy.internal.client.gui.OperationGuideOverlay
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapCost
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapSelection
import org.academy.internal.common.ability.teleport.map.ChunkMapClientState
import org.academy.internal.common.sounds.SkillSounds
import org.academy.internal.gui.map.ChunkMapRenderer
import org.academy.internal.gui.map.ChunkMapRenderer.Geometry
import org.academy.internal.gui.map.ChunkMapSelection
import org.academy.internal.gui.map.ChunkMapSelection.SourceGesture
import org.misaka.MisakaNetworkClient
import java.util.*
import kotlin.math.ceil
import kotlin.math.floor

class ChunkLeapScreen : UiScreen(Component.translatable("skill.academy.chunk_leap"), AcademyGuiFont.get()) {
    private enum class Page { BLOCKS, ENTITIES }

    private val mapFont = AcademyGuiFont.get()
    private val selection = ChunkMapSelection()
    private val viewClient = ChunkMapViewClient()
    private val centerByDimension = mutableMapOf<String, DoubleArray>()
    private var mapTexture: ChunkMapTexture? = null
    private lateinit var renderer: ChunkMapRenderer
    private var dimensions = emptyList<ResourceKey<Level>>()
    private var dimensionIndex = 0
    private var dimension = ChunkMapViewClient.playerDimension()
    private val dimensionId get() = dimension.identifier().toString()

    private var page = Page.BLOCKS
    private var placingTarget = false
    private var panButton = -1
    private var panChunkX = 0.0
    private var panChunkZ = 0.0
    private var zoom = 1.0
    private var blockGesture: BlockGesture? = null
    private var statusMessage: Component = Component.empty()
    private var statusColor = MUTED
    private var statusFrames = 0
    private var pendingOpId: UUID? = null
    private var pendingTeleportId: UUID? = null
    private var confirmation: Confirmation? = null
    private var confirmationUntil = 0L
    private var teleportDeadline = 0L
    private val operationGuide = OperationGuideOverlay()

    private val buttonRects = hashMapOf<String, Rect>()
    private var executeRect: Rect? = null
    private lateinit var workspace: Workspace
    private lateinit var coordinateXBox: EditBox
    private lateinit var coordinateZBox: EditBox
    private var coordinateBoxesVisible = false
    private var inspectedChunk = Long.MIN_VALUE
    private var lastInspectRequestMs = 0L
    private var hoveredChunk = Long.MIN_VALUE
    private var lastMouseX = Double.NaN
    private var lastMouseY = Double.NaN
    private val dataListener = ChunkMapClientState.Listener(::onDataChanged)

    override fun getFont(): Font = mapFont

    private var swapDeadline = 0L

    override fun onInit() {
        try {
            initializeMap()
        } catch (failure: Throwable) {
            closeMap()
            throw failure
        }
    }

    private fun initializeMap() {
        workspace = createWorkspace()
        buttonRects.clear()
        executeRect = null
        coordinateBoxesVisible = false
        operationGuide.reset()

        coordinateXBox = createCoordinateBox("chunk_leap.coord.x_hint")
        coordinateZBox = createCoordinateBox("chunk_leap.coord.z_hint")

        dimensions = discoverDimensions()
        dimensionIndex = dimensions.indexOf(dimension).coerceAtLeast(0)
        if (mapTexture == null) {
            val texture = ChunkMapTexture(0, 0)
            mapTexture = texture
            renderer = ChunkMapRenderer(texture)
        }
        zoom = minZoom()
        if (!ChunkMapClientState.isActive(dimensionId, viewClient.epoch())) {
            viewClient.newEpoch()
            ChunkMapClientState.openView(dimension, viewClient.epoch(), dataListener)
        }
        jumpToPlayer(false)
    }

    override fun removed() {
        try {
            super.removed()
        } finally {
            closeMap()
        }
    }

    private fun closeMap() {
        ChunkMapClientState.removeListener(dataListener)
        val texture = mapTexture ?: return
        mapTexture = null
        pendingOpId = null
        pendingTeleportId = null
        try {
            if (!ChunkMapClientState.isActive(dimensionId, viewClient.epoch())) return
            ChunkMapClientState.endView(viewClient.epoch())
            if (ChunkLeapGodView.isActive() || ChunkLeapGodViewClient.isReady()) {
                ChunkLeapGodViewClient.reset()
                if (minecraft.connection != null) {
                    MisakaNetworkClient.send(ChunkLeapPackets.GodViewRequestPacket(dimensionId, 0, 0, false))
                }
            }
            if (minecraft.connection != null) viewClient.release(dimension)
        } finally {
            texture.close()
        }
    }

    private fun discoverDimensions(): List<ResourceKey<Level>> =
        minecraft.connection?.levels().orEmpty()
            .sortedBy { it.identifier().toString() }
            .ifEmpty { listOf(minecraft.level?.dimension() ?: dimension) }

    private fun onDataChanged() {
        if (!ChunkMapClientState.isActive(dimensionId, viewClient.epoch())) return
        for (result in ChunkMapClientState.drainSwapResults()) {
            if (result.opId != pendingOpId) continue
            if (result.success) {
                flash("chunk_leap.status.swapped", GOOD)
                inspectedChunk = Long.MIN_VALUE
                syncAnchor()
            } else {
                flash(result.reasonKey, DANGER)
            }
            pendingOpId = null
        }
        for (result in ChunkMapClientState.drainTeleportResults()) {
            if (result.opId != null) {
                if (result.opId != pendingTeleportId) continue
                pendingTeleportId = null
            }
            if (result.success) flash("chunk_leap.status.teleported", GOOD)
            else flash(result.reasonKey, DANGER)
        }
    }

    private fun submitCoordinates() {
        try {
            val x = coordinateValue(coordinateXBox.value)
            val z = coordinateValue(coordinateZBox.value)
            panChunkX = (x shr 4).toDouble()
            panChunkZ = (z shr 4).toDouble()
            zoom = minZoom()
            syncAnchor()
            flash("chunk_leap.status.moved", MUTED)
            clearCoordinateFocus()
        } catch (_: RuntimeException) {
            flash("chunk_leap.coord.invalid", DANGER)
        }
    }

    private fun createCoordinateBox(hintKey: String): EditBox =
        addRenderableWidget(EditBox(mapFont, 0, 0, 1, 11, Component.translatable(hintKey)).apply {
            setHint(Component.literal("0"))
            visible = false
            setMaxLength(12)
            isBordered = false
            setTextColor(TEXT)
        })

    private fun jumpToPlayer(ownDimensionOnly: Boolean) {
        val player = minecraft.player
        if (player != null && player.level().dimension() == dimension) {
            val chunk = player.chunkPosition()
            panChunkX = chunk.x.toDouble()
            panChunkZ = chunk.z.toDouble()
        } else if (ownDimensionOnly && player != null) {
            switchDimension(player.level().dimension())
            return
        } else {
            val remembered = centerByDimension[dimensionId]
            panChunkX = remembered?.get(0) ?: 0.0
            panChunkZ = remembered?.get(1) ?: 0.0
        }
        viewClient.invalidate()
        ensureAnchorCoversView()
    }

    private fun switchDimension(next: ResourceKey<Level>) {
        if (next == dimension) return
        cancelMapGesture()
        centerByDimension[dimensionId] = doubleArrayOf(panChunkX, panChunkZ)
        dimension = next
        dimensionIndex = dimensions.indexOf(next)
        viewClient.newEpoch()
        ChunkMapClientState.beginView(dimension, viewClient.epoch())
        jumpToPlayer(false)
        syncAnchor()
        flash("chunk_leap.status.dimension", MUTED)
    }

    private fun cycleDimension(direction: Int) {
        if (dimensions.isEmpty()) return
        switchDimension(dimensions[(dimensionIndex + direction).mod(dimensions.size)])
    }

    private fun syncAnchor() {
        val texture = mapTexture ?: return
        val minX = (panChunkX - ChunkMapTexture.WINDOW_CHUNKS / 2.0).toInt()
        val minZ = (panChunkZ - ChunkMapTexture.WINDOW_CHUNKS / 2.0).toInt()
        texture.reanchor(minX, minZ)
        renderer.resyncAll(dimension)
        viewClient.invalidate()
    }

    private data class Rect(val x: Int, val y: Int, val width: Int, val height: Int) {
        val right get() = x + width
        val bottom get() = y + height

        fun contains(mouseX: Double, mouseY: Double): Boolean =
            mouseX >= x && mouseX < right && mouseY >= y && mouseY < bottom

        fun contains(mouseX: Int, mouseY: Int): Boolean =
            mouseX in x until right && mouseY in y until bottom
    }

    private data class Workspace(
        val frame: Rect,
        val titleBounds: Rect,
        val tabs: Rect,
        val dimensionPicker: Rect,
        val titleY: Int,
        val headerBottom: Int,
        val tools: Rect,
        val map: Rect,
        val summary: Rect,
        val footer: Rect
    )

    private fun createWorkspace(): Workspace {
        val inset = (minOf(width, height) / 32).coerceIn(4, 14)
        val frame = Rect(inset, inset, width - 2 * inset, height - 2 * inset)
        val pad = if (height < 200) 4 else 6
        val guideLabelWidth = if (width >= 350) {
            mapFont.width(Component.translatable("screen.academy.operation_guide"))
        } else {
            mapFont.width("?")
        }
        val titleLeft = frame.x + 12
        val titleRight = titleLeft + mapFont.width(title) + 8
        val tabsWidth = maxOf(
            mapFont.width(Component.translatable("chunk_leap.page.blocks")),
            mapFont.width(Component.translatable("chunk_leap.page.entities"))
        ) * 2 + 16
        val tabsLeft = (width - tabsWidth) / 2
        val guideWidth = guideLabelWidth + 16
        val pickerRight = frame.right - guideWidth - 2
        val pickerWidth = (frame.width / 4).coerceIn(92, 142)
        val pickerMinLeft = tabsLeft + tabsWidth + 4
        val compactHeader = tabsLeft < titleRight || pickerRight - pickerMinLeft < 78
        val titleY = SkillTypography.centerY(frame.y + 5, CONTROL_H, mapFont)
        val tabs = Rect(tabsLeft, frame.y + if (compactHeader) 22 else 5, tabsWidth, CONTROL_H)
        val compactPickerFloor = minOf(titleRight, maxOf(titleLeft + 44, pickerRight - pickerWidth))
        val pickerLeft = maxOf(if (compactHeader) compactPickerFloor else pickerMinLeft, pickerRight - pickerWidth)
        val picker = Rect(pickerLeft, frame.y + 5, maxOf(0, pickerRight - pickerLeft), CONTROL_H)
        val titleLimitRight = if (compactHeader) minOf(picker.x, pickerRight) - 6 else tabs.x - 6
        val titleBounds = Rect(titleLeft, frame.y + 5, maxOf(0, titleLimitRight - titleLeft), CONTROL_H)
        val headerBottom = frame.y + if (compactHeader) 41 else 26
        val footer = Rect(frame.x, frame.bottom - FOOTER_H, frame.width, FOOTER_H)
        val sideWidth = minOf(frame.width - 92, (frame.width * 31 / 100).coerceIn(139, 300))
        val divider = frame.right - sideWidth
        val tools = Rect(frame.x + pad, headerBottom + 1, divider - frame.x - 2 * pad, 22)
        val map = Rect(tools.x, tools.bottom, tools.width, maxOf(1, footer.y - pad - tools.bottom))
        val summary = Rect(
            divider + pad, headerBottom + pad + 2, sideWidth - 2 * pad,
            maxOf(0, footer.y - headerBottom - 2 * pad - 2)
        )
        return Workspace(frame, titleBounds, tabs, picker, titleY, headerBottom, tools, map, summary, footer)
    }

    private fun minZoom(): Double {
        val map = workspace.map
        val largestSide = maxOf(map.width, map.height)
        val loadable = (ChunkLeapClientConfig.viewRadiusChunks() * 2).coerceIn(4, ChunkMapViewClient.MAX_REQUEST_SIDE)
        val usable = maxOf(4, loadable - 2) * 16.0
        return maxOf(0.05, largestSide / usable)
    }

    private fun clampZoom(value: Double): Double {
        val min = minZoom()
        return value.coerceIn(min, min * ZOOM_IN_FACTOR)
    }

    private fun blockXAt(mouseX: Double): Int {
        val g = geometry()
        return floor(g.centerChunkX * 16.0 + (mouseX - g.left - g.width / 2.0) * 16.0 / g.chunkSize()).toInt()
    }

    private fun blockZAt(mouseY: Double): Int {
        val g = geometry()
        return floor(g.centerChunkZ * 16.0 + (mouseY - g.top - g.height / 2.0) * 16.0 / g.chunkSize()).toInt()
    }

    private fun geometry(): Geometry {
        val map = workspace.map
        return Geometry(map.x, map.y, map.width, map.height, panChunkX, panChunkZ, zoom)
    }

    private fun chunkAt(mouseX: Double, mouseY: Double): ChunkPos {
        val g = geometry()
        val chunkX = floor(g.centerChunkX + (mouseX - g.left - g.width / 2.0) / g.chunkSize()).toInt()
        val chunkZ = floor(g.centerChunkZ + (mouseY - g.top - g.height / 2.0) / g.chunkSize()).toInt()
        return ChunkPos(chunkX, chunkZ)
    }

    private fun visibleRegion(): ChunkLeapRegion {
        val g = geometry()
        val halfWidth = ceil(g.width / 2.0 / g.chunkSize()).toInt()
        val halfHeight = ceil(g.height / 2.0 / g.chunkSize()).toInt()
        val minX = floor(panChunkX).toInt() - halfWidth
        val minZ = floor(panChunkZ).toInt() - halfHeight
        return ChunkLeapRegion.ofChunks(dimension, minX, minZ, halfWidth * 2, halfHeight * 2)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        if (pendingOpId != null && Util.getMillis() >= swapDeadline) {
            pendingOpId?.let(ChunkMapClientState::finish)
            pendingOpId = null
            flash("chunk_leap.status.teleport_timeout", DANGER)
        }
        if (pendingTeleportId != null && Util.getMillis() >= teleportDeadline) {
            pendingTeleportId?.let(ChunkMapClientState::finish)
            pendingTeleportId = null
            flash("chunk_leap.status.teleport_timeout", DANGER)
        }
        if (ChunkLeapGodView.isActive()) {
            operationGuide.reset()
            renderGodViewOverlay(graphics)
            return
        }
        zoom = clampZoom(zoom)
        viewClient.tick(dimension, visibleRegion(), ChunkLeapClientConfig.active().isAutoLoadMap)
        mapTexture?.let {
            renderer.applyTilePatches(dimension)
            it.upload()
        }

        val g = geometry()
        buttonRects.clear()
        renderHeader(graphics, mouseX, mouseY)
        renderMapTools(graphics, mouseX, mouseY)
        renderer.renderMap(graphics, g)
        graphics.fill(g.left, g.top, g.right(), g.bottom(), 0x26000000)
        renderer.renderGrid(graphics, g)
        if (page == Page.BLOCKS) renderBlockSelection(graphics, g, mouseX, mouseY)
        if (ChunkLeapClientConfig.showEntities() || page == Page.ENTITIES) {
            val hovered = renderer.hoveredMarker(g, mouseX.toDouble(), mouseY.toDouble(), dimension)
            renderer.renderMarkers(
                graphics, g, dimension, if (page == Page.ENTITIES) selectedEntityId() else -1,
                hovered?.entityId ?: -1, minecraft.player?.uuid
            )
        }
        updateHoverInspection(mouseX, mouseY)
        renderCompass(graphics, g)
        SkillChromeDraw.strokeRectExact(graphics, g.left, g.top, g.width, g.height, BORDER_DIM)

        renderSidePanel(graphics, mouseX, mouseY)
        if (coordinateBoxesVisible) {
            coordinateXBox.extractRenderState(graphics, mouseX, mouseY, a)
            coordinateZBox.extractRenderState(graphics, mouseX, mouseY, a)
        }
        renderFooter(graphics, mouseX, mouseY)
        if (hasConfirmation()) {
            operationGuide.reset()
        } else {
            operationGuide.render(
                graphics, mapFont, mouseX, mouseY, workspace.frame.right, workspace.titleY,
                Component.translatable(if (page == Page.BLOCKS) "chunk_leap.guide.blocks" else "chunk_leap.guide.entities")
            )
        }
        if (statusFrames > 0) statusFrames--
        renderEntityTooltip(graphics, mouseX, mouseY)
    }

    private fun renderBlockSelection(graphics: GuiGraphicsExtractor, g: Geometry, mouseX: Int, mouseY: Int) {
        val gesture = blockGesture
        val candidate = gesture?.candidate
        val draft = candidate?.replacement ?: selection.source()
        val source = if (dimension == draft.dimension) draft.chunks else emptySet()
        val shape = ChunkMapSelection.wireShape(draft)
        val anchor = selection.target()
        val target = anchor?.takeIf { it.dimension == dimension }?.place(shape)
        val targetChunks = target?.chunks()?.toSet().orEmpty()
        renderer.renderSelection(graphics, g, source, targetChunks, candidate?.valid() == false)

        if (shape != null && placingTarget && panButton == -1 && !hasConfirmation()
            && (gesture == null || gesture.sourceEdit == null && !gesture.dragged)
            && workspace.map.contains(mouseX, mouseY)
        ) {
            val previewAnchor = targetAnchorAt(mouseX.toDouble(), mouseY.toDouble())
            if (previewAnchor != anchor) {
                previewAnchor.place(shape)?.let { renderer.renderTargetPreview(graphics, g, it.chunks()) }
            }
        }
        val sourceLabel = renderRegionLabel(graphics, g, source, false, null)
        renderRegionLabel(graphics, g, targetChunks, true, sourceLabel)
    }

    private fun renderRegionLabel(
        graphics: GuiGraphicsExtractor,
        g: Geometry,
        chunks: Set<ChunkPos>,
        target: Boolean,
        avoid: Rect?
    ): Rect? {
        if (g.height < 16) return null
        val visible = chunks.asSequence()
            .filter {
                it.x in g.minVisibleChunkX()..g.maxVisibleChunkX() &&
                        it.z in g.minVisibleChunkZ()..g.maxVisibleChunkZ()
            }
            .minWithOrNull(compareBy({ it.z }, { it.x })) ?: return null
        val label = Component.translatable(if (target) "chunk_leap.region.b" else "chunk_leap.region.a")
        val w = mapFont.width(label) + 6
        if (w + 4 >= g.width) return null
        val x = g.screenX(visible.x.toDouble()).toInt().coerceIn(g.left + 2, g.right() - w - 2)
        var y = (g.screenZ(visible.z.toDouble()).toInt() - 14).coerceIn(g.top + 2, g.bottom() - 14)
        if (avoid != null && x < avoid.right && x + w > avoid.x && y < avoid.bottom && y + 12 > avoid.y) {
            y = (avoid.bottom + 2).coerceIn(g.top + 2, g.bottom() - 14)
        }
        val rect = Rect(x, y, w, 12)
        fill(graphics, rect, 0xCF151C20.toInt())
        graphics.text(mapFont, label, x + 3, y + 2, if (target) ACCENT else TEXT, false)
        return rect
    }

    private fun targetAnchorAt(mouseX: Double, mouseY: Double) =
        ChunkMapSelection.Anchor(dimension, chunkAt(mouseX, mouseY))

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        if (ChunkLeapGodView.isActive()) return
        extractBlurredBackground(graphics)
        extractTransparentBackground(graphics)
    }

    private fun renderHeader(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val frame = workspace.frame
        SkillChromeDraw.drawTerminalFrame(graphics, frame.x, frame.y, frame.width, frame.height)
        SkillChromeDraw.drawTitleAccentTick(graphics, frame.x + 6, frame.y + 8, 10, ACCENT)
        val headerBottom = workspace.headerBottom
        graphics.fill(frame.x + 8, headerBottom, frame.right - 8, headerBottom + 1, SkillGuiTokens.DIVIDER_STRONG)
        val divider = (workspace.map.right + workspace.summary.x) / 2
        graphics.fill(divider, headerBottom + 2, divider + 1, workspace.footer.y - 1, BORDER_DIM)
        val titleBounds = workspace.titleBounds
        SkillTypography.drawLabel(
            graphics, mapFont, title, titleBounds.x, titleBounds.y, titleBounds.width, titleBounds.height,
            TEXT, mouseX, mouseY
        )

        val tabs = workspace.tabs
        val half = tabs.width / 2
        control(
            graphics, "page_blocks", Rect(tabs.x, tabs.y, half, tabs.height),
            Component.translatable("chunk_leap.page.blocks"), page == Page.BLOCKS, mouseX, mouseY
        )
        control(
            graphics, "page_entities", Rect(tabs.x + half, tabs.y, half, tabs.height),
            Component.translatable("chunk_leap.page.entities"), page == Page.ENTITIES, mouseX, mouseY
        )

        val picker = workspace.dimensionPicker
        if (picker.width < 32) return
        control(
            graphics, "dim_prev", Rect(picker.x, picker.y, 12, picker.height),
            Component.literal("‹"), false, mouseX, mouseY
        )
        control(
            graphics, "dim_next", Rect(picker.right - 12, picker.y, 12, picker.height),
            Component.literal("›"), false, mouseX, mouseY
        )
        val name = dimensionName(dimension)
        val view = Component.translatable("chunk_leap.view.dimension", name)
        val textWidth = picker.width - 28
        val label = if (mapFont.width(view) <= textWidth) view else name
        centered(graphics, label, picker.x + 14, workspace.titleY, textWidth, DIM)
    }

    private fun renderMapTools(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val tools = workspace.tools
        val y = SkillTypography.centerY(tools.y + 3, CONTROL_H, mapFont)
        val showReselect = page == Page.ENTITIES && selection.entity().source != null
        val label = when {
            page == Page.BLOCKS -> if (placingTarget) "chunk_leap.tool.place_b" else "chunk_leap.tool.select_a"
            showReselect -> "chunk_leap.tool.place_entity"
            else -> "chunk_leap.tool.select_entity"
        }
        val reselect = Component.translatable("chunk_leap.entity.reselect")
        val showSelf = tools.width >= 180
        val primaryWidth = when {
            page == Page.BLOCKS -> 38
            showReselect -> minOf(mapFont.width(reselect) + 8, tools.width / 2)
            else -> 0
        }
        val selfWidth = 18
        val controlsWidth = primaryWidth + if (showSelf) selfWidth + 3 else 0
        val available = tools.width - controlsWidth - 4
        val current = Component.translatable(label)
        val hint = Component.translatable("chunk_leap.tool.coordinates", current)
        fitText(graphics, if (mapFont.width(hint) <= available) hint else current, tools.x, y, available, DIM)
        var cursorRight = tools.right
        if (showSelf) {
            cursorRight -= selfWidth
            val selfRect = Rect(cursorRight, tools.y + 3, selfWidth, CONTROL_H)
            control(graphics, "jump_self", selfRect, Component.literal("⌖"), false, mouseX, mouseY)
            if (selfRect.contains(mouseX, mouseY)) {
                graphics.setTooltipForNextFrame(
                    mapFont,
                    Component.translatable("chunk_leap.status.moved"),
                    mouseX,
                    mouseY
                )
            }
            cursorRight -= 3
        }
        if (page == Page.BLOCKS) {
            control(
                graphics, "slot_source", Rect(cursorRight - 38, tools.y + 3, 18, CONTROL_H),
                Component.literal("A"), !placingTarget, mouseX, mouseY
            )
            control(
                graphics, "slot_target", Rect(cursorRight - 18, tools.y + 3, 18, CONTROL_H),
                Component.literal("B"), placingTarget, mouseX, mouseY
            )
        } else if (showReselect) {
            control(
                graphics, "entity_reset", Rect(cursorRight - primaryWidth, tools.y + 3, primaryWidth, CONTROL_H),
                reselect, false, mouseX, mouseY
            )
        }
    }

    private fun control(
        graphics: GuiGraphicsExtractor,
        id: String,
        rect: Rect,
        label: Component,
        active: Boolean,
        mouseX: Int,
        mouseY: Int
    ) {
        buttonRects[id] = rect
        val hover = rect.contains(mouseX, mouseY)
        SkillChromeDraw.drawPlaneControl(
            graphics, rect.x, rect.y, rect.width, rect.height,
            selected = active, hovered = hover, accentColor = ACCENT
        )
        centered(
            graphics, label, rect.x + 2, SkillTypography.centerY(rect.y, rect.height, mapFont),
            rect.width - 4, if (active || hover) TEXT else DIM
        )
    }

    private fun centered(graphics: GuiGraphicsExtractor, label: Component, x: Int, y: Int, available: Int, color: Int) {
        fitText(graphics, label, x + maxOf(0, (available - mapFont.width(label)) / 2), y, available, color)
    }

    private fun fitText(graphics: GuiGraphicsExtractor, label: Component, x: Int, y: Int, available: Int, color: Int) {
        if (available <= 0) return
        if (mapFont.width(label) <= available) {
            graphics.text(mapFont, label, x, y, color, false)
        } else {
            val ellipsisWidth = mapFont.width("…")
            if (available < ellipsisWidth) return
            val shortened = mapFont.plainSubstrByWidth(label.string, available - ellipsisWidth)
            graphics.text(mapFont, "$shortened…", x, y, color, false)
        }
    }

    private fun fill(graphics: GuiGraphicsExtractor, rect: Rect, color: Int) {
        graphics.fill(rect.x, rect.y, rect.right, rect.bottom, color)
    }

    private fun dimensionName(dimension: ResourceKey<Level>): Component = when (dimension) {
        Level.OVERWORLD -> Component.translatable("chunk_leap.view.overworld")
        Level.NETHER -> Component.translatable("chunk_leap.view.nether")
        Level.END -> Component.translatable("chunk_leap.view.end")
        else -> Component.literal(dimension.identifier().toString())
    }

    private fun renderCompass(graphics: GuiGraphicsExtractor, g: Geometry) {
        if (g.height < 32) return
        val x = g.right() - 20
        val y = g.top + 9
        graphics.fill(x - 7, y - 3, x + 8, y + 24, INSET)
        graphics.fill(x, y, x + 1, y + 13, TEXT)
        for (step in 1..3) {
            graphics.fill(x - step, y + step, x - step + 1, y + step + 1, TEXT)
            graphics.fill(x + step, y + step, x + step + 1, y + step + 1, TEXT)
        }
        centered(graphics, Component.translatable("chunk_leap.view.north"), x - 7, y + 14, 15, TEXT)
    }

    private fun updateHoverInspection(mouseX: Int, mouseY: Int) {
        lastMouseX = mouseX.toDouble()
        lastMouseY = mouseY.toDouble()
        if (!workspace.map.contains(mouseX, mouseY)) {
            hoveredChunk = Long.MIN_VALUE
            return
        }
        val chunk = chunkAt(lastMouseX, lastMouseY)
        val key = ChunkPos.pack(chunk.x, chunk.z)
        hoveredChunk = key
        if (ChunkMapClientState.inspection(dimensionId, chunk.x, chunk.z) != null) {
            inspectedChunk = key
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastInspectRequestMs < 250L) return
        lastInspectRequestMs = now
        inspectedChunk = key
        MisakaNetworkClient.send(
            ChunkLeapPackets.InspectRequestPacket(
                dimensionId,
                viewClient.epoch(),
                chunk.x,
                chunk.z
            )
        )
    }

    private fun renderInspection(graphics: GuiGraphicsExtractor, x: Int, startY: Int) {
        if (hoveredChunk == Long.MIN_VALUE) return
        val chunk = ChunkPos.unpack(hoveredChunk)
        val report = ChunkMapClientState.inspection(dimensionId, chunk.x, chunk.z)
        var y = startY
        graphics.text(mapFont, Component.translatable("chunk_leap.inspect.title"), x, y, DIM)
        y += 10
        graphics.text(mapFont, Component.translatable("chunk_leap.inspect.chunk", chunk.x, chunk.z), x, y, ACCENT)
        y += 10
        if (report == null) {
            graphics.text(mapFont, Component.translatable("chunk_leap.inspect.pending"), x, y, MUTED)
            return
        }
        if (!report.loaded()) {
            graphics.text(mapFont, Component.translatable("chunk_leap.inspect.unloaded"), x, y, MUTED)
            return
        }
        val surface =
            Component.translatable("chunk_leap.inspect.surface", shortId(report.surfaceBlock()), report.surfaceY())
        graphics.text(mapFont, surface, x, y, TEXT)
        y += 10
        if (report.biome().isNotEmpty()) {
            val biome = Component.translatable("chunk_leap.inspect.biome", shortId(report.biome()))
            graphics.text(mapFont, biome, x, y, TEXT)
            y += 10
        }
        graphics.text(mapFont, Component.translatable("chunk_leap.inspect.entities", report.entityCount()), x, y, TEXT)
        y += 11
        for (entry in report.palette()) {
            graphics.text(mapFont, Component.literal("· ${shortId(entry.blockId)} ×${entry.count}"), x, y, MUTED)
            y += 9
        }
    }

    private fun shortId(id: String): String = id.substringAfter(':')

    private fun renderSidePanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val rail = workspace.summary
        val x = rail.x
        val y = rail.y
        val w = rail.width
        val blocks = page == Page.BLOCKS
        val label = Component.translatable(if (blocks) "chunk_leap.side.swap" else "chunk_leap.side.teleport")
        fitText(graphics, label, x, y, w, TEXT)
        val rowHeight = if (rail.height < 112) 20 else 23
        val rowA = Rect(x, y + 13, w, rowHeight)
        val rowB = Rect(x, rowA.bottom + 3, w, rowHeight)
        if (blocks) {
            val source = sourceShape()
            renderRegionRow(graphics, rowA, source, false, mouseX, mouseY)
            renderRegionRow(graphics, rowB, targetShape(source), true, mouseX, mouseY)
        } else {
            renderEntityDetails(graphics, rowA, rowB)
        }

        var cursor = rowB.bottom + 5
        if (cursor < rail.bottom) graphics.fill(x, cursor, rail.right, cursor + 1, BORDER_DIM)
        cursor += 6
        coordinateBoxesVisible = cursor + 29 <= rail.bottom
        coordinateXBox.visible = coordinateBoxesVisible
        coordinateZBox.visible = coordinateBoxesVisible
        if (coordinateBoxesVisible) {
            fitText(graphics, Component.translatable("chunk_leap.coord.label"), x, cursor, w, DIM)
            cursor += 12
            val half = (w - 4) / 2
            renderCoordinateField(graphics, "X", Rect(x, cursor, half, CONTROL_H), coordinateXBox)
            renderCoordinateField(graphics, "Z", Rect(x + half + 4, cursor, w - half - 4, CONTROL_H), coordinateZBox)
            cursor += CONTROL_H + 5
        } else {
            clearCoordinateFocus()
        }

        if (cursor + 13 > rail.bottom) return
        val map = ChunkMapClientState.map(dimensionId)
        var total = map.total()
        var loaded = map.loaded()
        if (total <= 0) {
            val visible = visibleRegion()
            total = visible.chunkCount().toInt()
            loaded = total - ChunkMapClientState.missingTileCount(dimension, visible)
        }
        fitText(graphics, Component.translatable("chunk_leap.side.loaded", loaded, total), x, cursor, w, DIM)
        if (loaded < total && total > 0) {
            graphics.fill(x, cursor + 11, rail.right, cursor + 12, BORDER_DIM)
            graphics.fill(x, cursor + 11, x + w * loaded / total, cursor + 12, TEXT)
        }
        cursor += 17
        if (cursor + mapFont.lineHeight <= rail.bottom) {
            graphics.enableScissor(x, cursor, rail.right, rail.bottom)
            renderInspection(graphics, x, cursor)
            graphics.disableScissor()
        }
    }

    private fun renderCoordinateField(graphics: GuiGraphicsExtractor, axis: String, rect: Rect, box: EditBox) {
        SkillChromeDraw.drawUnderlineInput(
            graphics, rect.x, rect.y, rect.width, rect.height, box.isFocused, accentColor = ACCENT
        )
        val textY = SkillTypography.centerY(rect.y, rect.height, mapFont)
        graphics.text(mapFont, axis, rect.x + 4, textY, DIM, false)
        box.x = rect.x + 14
        box.y = textY
        box.width = rect.width - 16
    }

    private fun renderRegionRow(
        graphics: GuiGraphicsExtractor,
        row: Rect,
        shape: ChunkLeapSelection?,
        target: Boolean,
        mouseX: Int,
        mouseY: Int
    ) {
        val label = Component.translatable(if (target) "chunk_leap.region.b" else "chunk_leap.region.a")
        if (shape == null) {
            renderSummaryRow(
                graphics,
                row,
                label,
                Component.translatable("chunk_leap.region.none"),
                null,
                target,
                false
            )
            return
        }
        buttonRects[if (target) "region_target" else "region_source"] = row
        val bounds = shape.bounds()
        val size = Component.translatable("chunk_leap.region.count", shape.count(), bounds.width, bounds.height)
        renderSummaryRow(
            graphics,
            row,
            label,
            dimensionName(shape.dimension),
            size,
            target,
            row.contains(mouseX, mouseY)
        )
    }

    private fun renderSummaryRow(
        graphics: GuiGraphicsExtractor,
        row: Rect,
        label: Component,
        value: Component,
        detail: Component?,
        target: Boolean,
        hover: Boolean
    ) {
        fill(graphics, row, if (hover) 0x28FFFFFF else INSET)
        if (target) graphics.fill(row.x, row.y, row.x + 1, row.bottom, ACCENT)
        val x = row.x + 5
        val valueX = x + mapFont.width(label) + 6
        val remaining = row.right - valueX - 4
        val singleLine = detail == null || mapFont.width(value) + 7 + mapFont.width(detail) <= remaining
        val textY = row.y + if (singleLine) 8 else 3
        graphics.text(mapFont, label, x, textY, if (target) ACCENT else TEXT, false)
        fitText(graphics, value, valueX, textY, remaining, DIM)
        if (detail != null) {
            val detailX = if (singleLine) valueX + mapFont.width(value) + 7 else valueX
            fitText(graphics, detail, detailX, if (singleLine) textY else textY + 10, row.right - detailX - 4, TEXT)
        }
    }

    private data class Validation(val valid: Boolean, val component: Component)

    private fun validationMessage(): Validation {
        fun invalid(key: String, vararg args: Any) = Validation(false, Component.translatable(key, *args))

        if (pendingTeleportId != null) return invalid("chunk_leap.validate.preparing")
        if (pendingOpId != null) {
            val progress = ChunkMapClientState.preloadProgress(pendingOpId)
                ?: return invalid("chunk_leap.validate.preparing")
            if (!progress.ready) {
                return invalid("chunk_leap.validate.preloading", Math.round(progress.fraction() * 100))
            }
            return invalid("chunk_leap.validate.committing")
        }
        if (page == Page.ENTITIES) {
            val draft = selection.entity()
            val source = draft.source ?: return invalid("chunk_leap.validate.entity_none")
            if (draft.target == null) return invalid("chunk_leap.validate.entity_pick_destination")
            if (source.structure != null && source.dimension != ChunkMapViewClient.playerDimension()) {
                return invalid("chunk_leap.reason.structure_dimension")
            }
            return Validation(true, Component.translatable("chunk_leap.validate.entity_ready"))
        }

        val source = sourceShape() ?: return invalid("chunk_leap.validate.no_source")
        val target = targetShape(source) ?: return invalid("chunk_leap.validate.no_target")
        val max = ChunkMapSelection.blockLimit(ChunkLeapClientConfig.maxRegionChunks())
        if (source.count() > max) return invalid("chunk_leap.validate.too_large", max)
        if (source.dimension == target.dimension && source.chunks().any(target.chunks()::contains)) {
            return invalid("chunk_leap.reason.overlap")
        }
        if (source.dimension == dimension) {
            val missing = ChunkMapClientState.missingTileCount(dimension, source.bounds())
            if (missing > 0) return invalid("chunk_leap.validate.loading", missing)
        }
        if (target.dimension == dimension) {
            val missing = ChunkMapClientState.missingTileCount(dimension, target.bounds())
            if (missing > 0) return invalid("chunk_leap.validate.loading", missing)
        }
        return Validation(true, Component.translatable("chunk_leap.validate.ok"))
    }

    private fun sourceShape(): ChunkLeapSelection? = ChunkMapSelection.wireShape(selection.source())

    private fun targetShape(source: ChunkLeapSelection?): ChunkLeapSelection? = selection.target()?.place(source)

    private fun renderFooter(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val footer = workspace.footer
        val confirming = hasConfirmation()
        val label = Component.translatable(
            when {
                confirming -> "chunk_leap.action.confirm"
                page == Page.BLOCKS -> "chunk_leap.action.swap"
                else -> "chunk_leap.action.teleport"
            }
        )
        val actionWidth = minOf(footer.width / 2, maxOf(64, mapFont.width(label) + 12))
        val action = Rect(footer.right - actionWidth - 6, footer.y + 5, actionWidth, 18)
        executeRect = action
        val validation = validationMessage()
        val hover = action.contains(mouseX, mouseY)
        graphics.fill(footer.x + 8, footer.y, footer.right - 8, footer.y + 1, BORDER_DIM)
        SkillChromeDraw.drawPlaneControl(
            graphics, action.x, action.y, action.width, action.height,
            enabled = validation.valid, hovered = validation.valid && hover, primary = true, accentColor = ACCENT
        )
        centered(
            graphics, label, action.x + 3, SkillTypography.centerY(action.y, action.height, mapFont),
            action.width - 6, if (validation.valid) TEXT else MUTED
        )

        val info = if (page == Page.ENTITIES) {
            Component.translatable("chunk_leap.cost.entity", ChunkLeapCost.forEntityTeleport())
        } else {
            val cost = ChunkLeapCost.forSwap(sourceShape()?.count()?.toLong() ?: 0L, 0L)
            Component.translatable("chunk_leap.cost.minimum", cost)
        }
        val showFlash = !confirming && pendingOpId == null && pendingTeleportId == null && statusFrames > 0
        val status = when {
            confirming -> Component.translatable(
                if (page == Page.ENTITIES) "chunk_leap.confirm_entity.title" else "chunk_leap.confirm.title"
            )

            showFlash -> statusMessage
            else -> validation.component
        }
        val x = footer.x + 10
        val available = action.x - x - 6
        val color = if (showFlash) statusColor else TEXT
        val border = if (confirming || validation.valid) ACCENT else BORDER_DIM
        graphics.fill(x - 4, footer.y + 6, x - 3, footer.bottom - 6, border)
        val inline = !confirming && mapFont.width(status) + mapFont.width(info) + 18 <= available
        val textY = footer.y + if (inline) 10 else 5
        fitText(graphics, status, x, textY, available, color)
        if (confirming) {
            fitText(graphics, Component.translatable("chunk_leap.confirm.keys"), x, textY + 10, available, DIM)
        } else {
            val costX = if (inline) x + mapFont.width(status) + 12 else x
            if (inline) graphics.fill(costX - 6, textY + 1, costX - 5, textY + 8, BORDER_DIM)
            fitText(graphics, info, costX, if (inline) textY else textY + 10, available - (costX - x), DIM)
        }
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        val mouseX = e.x()
        val mouseY = e.y()
        if (ChunkLeapGodView.isActive()) return true

        val leftClick = e.button() == InputConstants.MOUSE_BUTTON_LEFT
        if (leftClick && executeRect?.contains(mouseX, mouseY) == true) {
            ClientUtil.playDownSound()
            clearCoordinateFocus()
            requestExecution()
            return true
        }
        if (blockGesture != null || panButton != -1) return true

        if (leftClick && (focusCoordinateBox(e, isDoubleClick, coordinateXBox)
                    || focusCoordinateBox(e, isDoubleClick, coordinateZBox))
        ) {
            return true
        }
        clearCoordinateFocus()

        for ((id, rect) in buttonRects) {
            if (!rect.contains(mouseX, mouseY)) continue
            if (!leftClick) return true
            ClientUtil.playDownSound()
            when (id) {
                "dim_prev" -> cycleDimension(-1)
                "dim_next" -> cycleDimension(1)
                "page_blocks" -> switchPage(Page.BLOCKS)
                "page_entities" -> switchPage(Page.ENTITIES)
                "slot_source" -> selectSourceSlot()
                "slot_target" -> selectTargetSlot()
                "jump_self" -> jumpToPlayer(true)
                "region_source" -> focusRegion(sourceShape())
                "region_target" -> focusRegion(targetShape(sourceShape()))
                "entity_reset" -> {
                    selection.selectEntity(null)
                    cancelConfirmation()
                }

                else -> return super.mouseClicked(e, isDoubleClick)
            }
            return true
        }

        if (!workspace.map.contains(mouseX, mouseY)) return super.mouseClicked(e, isDoubleClick)
        when {
            leftClick && page == Page.BLOCKS && e.hasControlDown() -> {
                beginBlockGesture(
                    mouseX,
                    mouseY,
                    if (e.hasShiftDown()) SourceGesture.SUBTRACT else SourceGesture.CONTROL
                )
            }

            e.button() == InputConstants.MOUSE_BUTTON_RIGHT || e.button() == InputConstants.MOUSE_BUTTON_MIDDLE
                    || leftClick && e.hasShiftDown() -> panButton = e.button()

            leftClick && page == Page.ENTITIES -> handleEntityClick(mouseX, mouseY)
            leftClick -> beginBlockGesture(mouseX, mouseY, if (placingTarget) null else SourceGesture.REPLACE)
        }
        return true
    }

    private fun switchPage(next: Page) {
        if (page == next) return
        cancelConfirmation()
        cancelMapGesture()
        operationGuide.reset()
        page = next
        buttonRects.remove("slot_source")
        buttonRects.remove("slot_target")
    }

    private fun focusRegion(shape: ChunkLeapSelection?) {
        if (shape == null) return
        switchDimension(shape.dimension)
        val bounds = shape.bounds()
        panChunkX = (bounds.minChunkX.toDouble() + bounds.maxChunkX() + 1) / 2
        panChunkZ = (bounds.minChunkZ.toDouble() + bounds.maxChunkZ() + 1) / 2
        syncAnchor()
    }

    private fun selectSourceSlot() {
        switchPage(Page.BLOCKS)
        cancelConfirmation()
        cancelMapGesture()
        placingTarget = false
    }

    private fun selectTargetSlot() {
        switchPage(Page.BLOCKS)
        cancelConfirmation()
        cancelMapGesture()
        placingTarget = selection.source().chunks.isNotEmpty()
        if (placingTarget) flash("chunk_leap.status.pick_target", MUTED)
    }

    private fun cancelMapGesture() {
        blockGesture = null
        panButton = -1
    }

    private fun beginBlockGesture(x: Double, y: Double, mode: SourceGesture?) {
        val anchor = chunkAt(x, y)
        blockGesture = BlockGesture(
            selection.source(), dimension, anchor, x, y, mode, ChunkLeapClientConfig.maxRegionChunks()
        ).apply { update(x, y, anchor) }
    }

    private class BlockGesture(
        private val original: ChunkMapSelection.Source,
        private val dimension: ResourceKey<Level>,
        val anchor: ChunkPos,
        private val startX: Double,
        private val startY: Double,
        val sourceEdit: SourceGesture?,
        val limit: Int
    ) {
        var candidate: ChunkMapSelection.Candidate? = null
            private set
        private var endpoint: ChunkPos? = null
        var dragged = false
            private set

        fun update(mouseX: Double, mouseY: Double, current: ChunkPos) {
            val dx = mouseX - startX
            val dy = mouseY - startY
            val wasDragged = dragged
            dragged = dragged || dx * dx + dy * dy >= DRAG_THRESHOLD_SQUARED || anchor != current
            if (sourceEdit != null && (candidate == null || wasDragged != dragged || current != endpoint)) {
                candidate = sourceEdit.candidate(original, dimension, anchor, current, dragged, limit)
                endpoint = current
            }
        }
    }

    private fun focusCoordinateBox(event: MouseButtonEvent, doubleClick: Boolean, box: EditBox): Boolean {
        if (!coordinateBoxesVisible || !box.isMouseOver(event.x(), event.y())) return false
        setCoordinateFocus(box)
        box.mouseClicked(event, doubleClick)
        return true
    }

    private fun setCoordinateFocus(box: EditBox) {
        setFocused(box)
        coordinateXBox.isFocused = box === coordinateXBox
        coordinateZBox.isFocused = box === coordinateZBox
    }

    private fun clearCoordinateFocus() {
        coordinateXBox.isFocused = false
        coordinateZBox.isFocused = false
        if (focused === coordinateXBox || focused === coordinateZBox) setFocused(null)
    }

    override fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean {
        if (ChunkLeapGodView.isActive()) {
            cancelMapGesture()
            return true
        }
        if (e.button() == panButton) {
            val size = geometry().chunkSize()
            panChunkX -= mouseX / size
            panChunkZ -= mouseY / size
            viewClient.invalidate()
            ensureAnchorCoversView()
            return true
        }
        val gesture = blockGesture
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT && gesture != null) {
            updateBlockGesture(gesture, e)
            return true
        }
        return super.mouseDragged(e, mouseX, mouseY)
    }

    private fun updateBlockGesture(gesture: BlockGesture, event: MouseButtonEvent) {
        val map = workspace.map
        val x = event.x().coerceIn(map.x.toDouble(), Math.nextDown(map.right.toDouble()))
        val y = event.y().coerceIn(map.y.toDouble(), Math.nextDown(map.bottom.toDouble()))
        gesture.update(event.x(), event.y(), chunkAt(x, y))
    }

    override fun mouseReleased(e: MouseButtonEvent): Boolean {
        if (ChunkLeapGodView.isActive()) {
            cancelMapGesture()
            return true
        }
        if (e.button() == panButton) {
            panButton = -1
            return true
        }
        val gesture = blockGesture
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT && gesture != null) {
            updateBlockGesture(gesture, e)
            blockGesture = null
            val candidate = gesture.candidate
            if (candidate != null) {
                applySourceGesture(gesture, candidate)
            } else if (!gesture.dragged && workspace.map.contains(e.x(), e.y())
                && selection.setTarget(targetAnchorAt(e.x(), e.y()))
            ) {
                SkillSoundClient.playLocal(SkillSounds.CHUNK_LEAP_SELECT)
                flash("chunk_leap.status.target_set", MUTED)
            }
            return true
        }
        return super.mouseReleased(e)
    }

    private fun applySourceGesture(gesture: BlockGesture, candidate: ChunkMapSelection.Candidate) {
        candidate.rejection?.let {
            flash(rejectionMessage(it, gesture.limit), DANGER)
            return
        }
        val changed = selection.apply(candidate)
        if (selection.source().chunks.isEmpty()) {
            placingTarget = false
        } else if (gesture.sourceEdit == SourceGesture.REPLACE || changed && candidate.original.chunks.isEmpty()) {
            placingTarget = true
            flash(if (selection.target() == null) "chunk_leap.status.pick_target" else "", MUTED)
        } else if (changed && gesture.sourceEdit == SourceGesture.CONTROL && !gesture.dragged) {
            val added = gesture.anchor in candidate.replacement.chunks
            flash(if (added) "chunk_leap.status.chunk_added" else "chunk_leap.status.chunk_removed", MUTED)
        }
    }

    private fun rejectionMessage(reason: ChunkMapSelection.Rejection, limit: Int): Component = when (reason) {
        ChunkMapSelection.Rejection.WRONG_DIMENSION -> Component.translatable("chunk_leap.validate.source_dimension")
        ChunkMapSelection.Rejection.COUNT ->
            Component.translatable("chunk_leap.validate.too_large", ChunkMapSelection.blockLimit(limit))

        ChunkMapSelection.Rejection.SPAN ->
            Component.translatable("chunk_leap.validate.selection_span", ChunkLeapSelection.MAX_OFFSET)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (ChunkLeapGodView.isActive()) {
            if (scrollY != 0.0) {
                ChunkLeapGodView.adjustHeight(scrollY < 0)
                flash("chunk_leap.status.height", MUTED)
            }
            return true
        }
        if (!workspace.map.contains(mouseX, mouseY)) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        val factor = if (scrollY > 0) 1.15 else 1 / 1.15
        val before = chunkAt(mouseX, mouseY)
        zoom = clampZoom(zoom * factor)
        val after = chunkAt(mouseX, mouseY)
        panChunkX += before.x - after.x
        panChunkZ += before.z - after.z
        ensureAnchorCoversView()
        viewClient.invalidate()
        return true
    }

    private fun ensureAnchorCoversView() {
        val texture = mapTexture ?: return
        val visible = visibleRegion()
        val covered = texture.coversWithMargin(
            visible.minChunkX, visible.minChunkZ, visible.maxChunkX(), visible.maxChunkZ(), ANCHOR_MARGIN_CHUNKS
        )
        if (!covered) syncAnchor()
    }

    override fun keyPressed(e: KeyEvent): Boolean {
        val key = e.key()
        if (coordinateXBox.isFocused || coordinateZBox.isFocused) {
            when (key) {
                InputConstants.KEY_ESCAPE -> clearCoordinateFocus()
                InputConstants.KEY_TAB -> setCoordinateFocus(if (coordinateXBox.isFocused) coordinateZBox else coordinateXBox)
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> submitCoordinates()
                else -> return super.keyPressed(e)
            }
            return true
        }
        if (handlePanKey(key)) return true
        if (ChunkLeapGodView.isActive()) {
            if (key == InputConstants.KEY_C || key == InputConstants.KEY_ESCAPE) exitGodView()
            return true
        }
        when (key) {
            InputConstants.KEY_TAB -> switchPage(if (page == Page.BLOCKS) Page.ENTITIES else Page.BLOCKS)
            InputConstants.KEY_1 -> selectSourceSlot()
            InputConstants.KEY_2 -> selectTargetSlot()
            InputConstants.KEY_LBRACKET -> cycleDimension(-1)
            InputConstants.KEY_RBRACKET -> cycleDimension(1)
            InputConstants.KEY_T -> teleportToHovered()
            InputConstants.KEY_F5 -> refreshMapCache()
            InputConstants.KEY_C -> toggleGodView()
            InputConstants.KEY_R -> {
                cancelConfirmation()
                cancelMapGesture()
                selection.clear()
                placingTarget = false
            }

            InputConstants.KEY_F -> {
                zoom = minZoom()
                jumpToPlayer(true)
                syncAnchor()
            }

            InputConstants.KEY_G -> {
                switchDimension(ChunkMapViewClient.playerDimension())
                minecraft.player?.chunkPosition()?.let {
                    panChunkX = it.x.toDouble()
                    panChunkZ = it.z.toDouble()
                }
                syncAnchor()
            }

            InputConstants.KEY_EQUALS, InputConstants.KEY_MINUS -> {
                zoom = clampZoom(if (key == InputConstants.KEY_EQUALS) zoom * 1.15 else zoom / 1.15)
                ensureAnchorCoversView()
                viewClient.invalidate()
            }

            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> requestExecution()
            InputConstants.KEY_ESCAPE -> {
                if (hasConfirmation()) {
                    cancelConfirmation()
                    flash("chunk_leap.status.cancelled", MUTED)
                } else {
                    onClose()
                }
            }

            else -> return super.keyPressed(e)
        }
        return true
    }

    private sealed interface Confirmation {
        data class Blocks(
            val source: ChunkMapSelection.Source,
            val anchor: ChunkMapSelection.Anchor,
            val movePlayers: Boolean
        ) : Confirmation

        data class Entity(
            val source: ChunkMapSelection.EntitySource,
            val target: ChunkMapSelection.EntityTarget,
            val alignDirection: Boolean
        ) : Confirmation
    }

    private fun fingerprint(): Confirmation? {
        if (page == Page.BLOCKS) {
            val anchor = selection.target() ?: return null
            return Confirmation.Blocks(selection.source(), anchor, ChunkLeapClientConfig.movePlayers())
        }
        val draft = selection.entity()
        val source = draft.source ?: return null
        val target = draft.target ?: return null
        val align = source.structure != null &&
                (InputConstants.isKeyDown(Minecraft.getInstance().window, InputConstants.KEY_LSHIFT) || InputConstants.isKeyDown(Minecraft.getInstance().window, InputConstants.KEY_RSHIFT))
        return Confirmation.Entity(source, target, align)
    }

    private fun hasConfirmation(): Boolean {
        val current = confirmation ?: return false
        if (Util.getMillis() >= confirmationUntil || current != fingerprint()) {
            cancelConfirmation()
            return false
        }
        return true
    }

    private fun cancelConfirmation() {
        confirmation = null
    }

    private fun requestExecution() {
        if (ChunkLeapGodView.isActive() || blockGesture != null || panButton != -1) return
        val result = validationMessage()
        if (!result.valid) {
            statusMessage = result.component
            statusColor = DANGER
            statusFrames = 90
            return
        }
        val operation = fingerprint() ?: return
        if (ChunkLeapClientConfig.confirmSwap() && !hasConfirmation()) {
            confirmation = operation
            confirmationUntil = Util.getMillis() + 10_000
            operationGuide.reset()
            return
        }
        cancelConfirmation()
        when (operation) {
            is Confirmation.Entity -> commitTeleport(operation)
            is Confirmation.Blocks -> commitSwap(operation)
        }
    }

    private fun commitTeleport(operation: Confirmation.Entity) {
        val source = operation.source
        val target = operation.target
        val id = UUID.randomUUID()
        val targetId = target.dimension.identifier().toString()
        val structure = source.structure
        val packet = if (structure == null) {
            ChunkLeapPackets.EntityTeleportPacket.forEntity(
                id, source.uuid ?: return, source.dimension.identifier().toString(), targetId, target.x, target.z
            )
        } else {
            ChunkLeapPackets.EntityTeleportPacket.forStructure(
                id, source.markerId, targetId, target.x, target.z, structure, operation.alignDirection
            )
        }
        ChunkMapClientState.startTeleport(id)
        pendingTeleportId = id
        teleportDeadline = Util.getMillis() + 30_000
        MisakaNetworkClient.send(packet)
        flash("chunk_leap.status.entity_requested", MUTED)
    }

    private fun commitSwap(operation: Confirmation.Blocks) {
        val source = ChunkMapSelection.wireShape(operation.source) ?: return
        val target = operation.anchor.place(source) ?: return
        val id = UUID.randomUUID()
        ChunkMapClientState.startSwap(id)
        swapDeadline = Util.getMillis() + 120_000
        pendingOpId = id
        MisakaNetworkClient.send(
            ChunkLeapPackets.SwapRequestPacket(
                id, source, target.dimension, target.originChunkX, target.originChunkZ, operation.movePlayers
            )
        )
        flash("chunk_leap.status.requested", MUTED)
    }

    private fun handleEntityClick(mouseX: Double, mouseY: Double) {
        val draft = selection.entity()
        if (draft.source == null) {
            val picked = renderer.pickMarker(geometry(), mouseX, mouseY, dimension)
            if (picked == null || picked.entityUuid == null && picked.structure == null) {
                flash("chunk_leap.status.entity_none", DANGER)
                return
            }
            selection.selectEntity(
                ChunkMapSelection.EntitySource(
                    dimension,
                    picked.entityUuid,
                    picked.structure,
                    picked.entityId,
                    picked.typeId,
                    picked.blockX,
                    picked.blockZ
                )
            )
            cancelConfirmation()
            flash("chunk_leap.status.entity_picked", MUTED)
            return
        }
        if (!draft.acceptsDimension(dimension)) {
            flash("chunk_leap.reason.structure_dimension", DANGER)
            return
        }
        val target = ChunkMapSelection.EntityTarget(dimension, blockXAt(mouseX), blockZAt(mouseY))
        if (selection.setEntityTarget(target)) {
            SkillSoundClient.playLocal(SkillSounds.CHUNK_LEAP_SELECT)
            cancelConfirmation()
            flash("chunk_leap.status.target_set", MUTED)
        }
    }

    private fun entityName(typeId: Int): Component {
        val type: EntityType<*>? = BuiltInRegistries.ENTITY_TYPE.byId(typeId)
        return type?.description ?: Component.literal("?")
    }

    private fun renderEntityTooltip(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (page != Page.ENTITIES) return
        val hovered = renderer.hoveredMarker(geometry(), mouseX.toDouble(), mouseY.toDouble(), dimension) ?: return
        val name = if (hovered.structure == null) entityName(hovered.typeId)
        else Component.translatable("chunk_leap.entity.physical_structure")
        graphics.setTooltipForNextFrame(mapFont, name, mouseX, mouseY)
    }

    private fun renderEntityDetails(graphics: GuiGraphicsExtractor, rowA: Rect, rowB: Rect) {
        val draft = selection.entity()
        val source = draft.source
        if (rowA.bottom <= workspace.summary.bottom) {
            val sourceName = when {
                source == null -> Component.translatable("chunk_leap.region.none")
                source.structure == null -> entityName(source.typeId)
                else -> Component.translatable("chunk_leap.entity.physical_structure")
            }
            renderSummaryRow(
                graphics, rowA, Component.translatable("chunk_leap.region.a"), sourceName,
                source?.let { dimensionName(it.dimension) }, false, false
            )
        }
        if (rowB.bottom <= workspace.summary.bottom) {
            val target = draft.target
            val destination = when {
                target != null -> dimensionName(target.dimension)
                source == null -> Component.translatable("chunk_leap.region.none")
                draft.acceptsDimension(dimension) -> Component.translatable("chunk_leap.entity.pick_destination")
                else -> Component.translatable("chunk_leap.reason.structure_dimension")
            }
            renderSummaryRow(
                graphics, rowB, Component.translatable("chunk_leap.region.b"), destination,
                target?.let { Component.literal("X ${it.x}  Z ${it.z}") }, true, false
            )
        }
    }

    private fun selectedEntityId(): Int {
        val source = selection.entity().source ?: return -1
        if (source.dimension != dimension) return -1
        return ChunkMapClientState.map(dimensionId).markers()
            .firstOrNull { source.matches(it.entityUuid, it.structure) }?.entityId ?: -1
    }

    private fun toggleGodView() {
        if (ChunkLeapGodView.isActive()) {
            exitGodView()
            return
        }
        if (hoveredChunk == Long.MIN_VALUE) {
            flash("chunk_leap.status.hover_first", DANGER)
            return
        }
        val chunk = ChunkPos.unpack(hoveredChunk)
        MisakaNetworkClient.send(
            ChunkLeapPackets.GodViewRequestPacket(dimensionId, chunk.minBlockX + 8, chunk.minBlockZ + 8, true)
        )
        flash("chunk_leap.status.god_view_requested", MUTED)
    }

    private fun exitGodView() {
        ChunkLeapGodViewClient.reset()
        MisakaNetworkClient.send(ChunkLeapPackets.GodViewRequestPacket(dimensionId, 0, 0, false))
        viewClient.invalidate()
        flash("chunk_leap.status.god_view_left", MUTED)
    }

    private fun renderGodViewOverlay(graphics: GuiGraphicsExtractor) {
        val label = Component.translatable("chunk_leap.god_view.caption")
        val padding = 6
        val boxWidth = mapFont.width(label) + padding * 2
        val x = (width - boxWidth) / 2
        graphics.fill(x, 6, x + boxWidth, 20, 0xA0101014.toInt())
        graphics.text(mapFont, label, x + padding, 10, ACCENT)
    }

    private fun handlePanKey(key: Int): Boolean {
        var forward = 0.0
        var strafe = 0.0
        when (key) {
            InputConstants.KEY_W -> forward = 1.0
            InputConstants.KEY_S -> forward = -1.0
            InputConstants.KEY_A -> strafe = -1.0
            InputConstants.KEY_D -> strafe = 1.0
            else -> return false
        }
        if (ChunkLeapGodView.isActive()) {
            ChunkLeapGodView.move(forward, strafe)
            requestGodViewAtCurrentFocus()
            return true
        }
        val step = 4.0
        panChunkX += strafe * step
        panChunkZ -= forward * step
        viewClient.invalidate()
        ensureAnchorCoversView()
        return true
    }

    private fun requestGodViewAtCurrentFocus() {
        MisakaNetworkClient.send(
            ChunkLeapPackets.GodViewRequestPacket(
                dimensionId, floor(ChunkLeapGodView.focusX()).toInt(), floor(ChunkLeapGodView.focusZ()).toInt(), true
            )
        )
    }

    private fun teleportToHovered() {
        if (hoveredChunk == Long.MIN_VALUE) {
            flash("chunk_leap.status.hover_first", DANGER)
            return
        }
        if (pendingOpId != null) {
            flash("chunk_leap.validate.committing", DANGER)
            return
        }
        val targetX = blockXAt(lastMouseX)
        val targetZ = blockZAt(lastMouseY)
        MisakaNetworkClient.send(ChunkLeapPackets.PlayerTeleportPacket(dimensionId, targetX, targetZ))
        flash("chunk_leap.status.teleport_requested", MUTED)
    }

    private fun refreshMapCache() {
        ChunkMapClientState.invalidateDimension(dimensionId)
        viewClient.newEpoch()
        ChunkMapClientState.beginView(dimension, viewClient.epoch())
        syncAnchor()
        flash("chunk_leap.status.refreshed", MUTED)
    }

    private fun flash(key: String, color: Int) {
        if (key.isEmpty()) statusFrames = 0
        else flash(Component.translatable(key), color)
    }

    private fun flash(message: Component, color: Int) {
        statusMessage = message
        statusColor = color
        statusFrames = 120
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val BORDER_DIM = SkillGuiTokens.DIVIDER_INNER
        private const val INSET = SkillGuiTokens.SURFACE_ROW
        private const val TEXT = SkillGuiTokens.TEXT_PRIMARY
        private const val DIM = SkillGuiTokens.TEXT_SECONDARY
        private const val MUTED = SkillGuiTokens.TEXT_MUTED
        private const val ACCENT = SkillGuiTokens.ACCENT_TELEPORT
        private const val GOOD = SkillGuiTokens.SEMANTIC_OK
        private const val DANGER = SkillGuiTokens.SEMANTIC_DANGER
        private const val FOOTER_H = SkillGuiTokens.FOOTER_HEIGHT
        private const val CONTROL_H = 16
        private const val DRAG_THRESHOLD_SQUARED = 9.0
        private const val ZOOM_IN_FACTOR = 8.0
        private const val ANCHOR_MARGIN_CHUNKS = 16

        @JvmStatic
        fun coordinateValue(value: String?): Int {
            val coordinate = value?.trim(Character::isWhitespace)
            return if (coordinate.isNullOrEmpty()) 0 else coordinate.toInt()
        }
    }
}
