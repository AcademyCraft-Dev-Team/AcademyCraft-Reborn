package org.academy.addon.client.mentalout

import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.serialization.JsonOps
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.CropBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import org.academy.addon.client.AddonResources
import org.academy.addon.common.mentalout.control.MentaloutRequestGuard
import org.academy.addon.common.mentalout.skills.lv5.WideAreaInterference
import org.academy.addon.registry.AddonSkillSounds
import org.academy.api.client.ability.program.ProgramUiGraphics
import org.academy.api.client.gui.chrome.SkillChromeDraw
import org.academy.api.client.gui.chrome.SkillGuiTokens
import org.academy.api.client.gui.chrome.SkillTypography
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.textBox
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.widget.AbstractWidget
import org.academy.api.client.gui.widget.TextInputWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.render.Render
import org.academy.api.client.resources.sounds.SkillSoundClient
import org.academy.api.common.entitycontrol.BlockWorkRegion
import org.academy.api.common.entitycontrol.MentalRosterRole
import org.academy.api.common.entitycontrol.WorkSelection
import org.academy.api.common.entitycontrol.WorkSettings
import org.misaka.MisakaNetworkClient
import java.util.*

class WideAreaInterferenceScreen : UiScreen(Component.translatable("screen.academy.wide_area_interference.title")) {
    private val selectedTargets = LinkedHashSet<UUID>()
    private val viewedTargets = LinkedHashSet<UUID>()
    private val pendingSelection = LinkedHashSet<UUID>()
    private val movementKeys = BooleanArray(4)
    private val zoomKeys = BooleanArray(2)
    private val turnKeys = BooleanArray(2)
    private var enrollmentTimeout = 0
    private var hoverText: String? = null
    private var rosterScroll = 0
    private var rosterFilter = 0
    private var panel = EMPTY_RECT
    private var roster = EMPTY_RECT
    private var display = EMPTY_RECT
    private var controls = EMPTY_RECT
    private var selectAllButton = EMPTY_RECT
    private var viewModeButton = EMPTY_RECT
    private var actionButtons: Array<Rect> = emptyArray()
    private var overlaySurface: OverlaySurface? = null
    private var layout: LayoutKey? = null
    private var uiScale = 0f
    private var bodyFontSize = 0f
    private var captionFontSize = 0f
    private var headingFontSize = 0f
    private var gap = 0
    private var inset = 0
    private var headerHeight = 0
    private var rowHeight = 0
    private var rosterFooterHeight = 0
    private var controlsFooterHeight = 0
    private var controlsHeaderHeight = 0
    private var armedAction: WideAreaInterference.Action? = null
    private var dragMode = DragMode.NONE
    private var dragStartX = 0.0
    private var dragStartY = 0.0
    private var dragEndX = 0.0
    private var dragEndY = 0.0
    private var additiveSelection = false
    private var subtractSelection = false
    private var resizeFace: Direction? = null
    private var beforeResize: RtsWorkBox? = null
    private var resizeRemainder = 0.0
    private var selectionPlaneY = 0.0
    private var regionFirst: BlockPos? = null
    private var regionLast: BlockPos? = null
    private var regionHeight = 1
    private var regionVerticalOffset = 0
    private var workOpen = false
    private var workPage = 0
    private var workScroll = 0
    private var workQueryTicks = 0
    private var queriedSelection: Set<UUID> = emptySet()
    private var workPanel = EMPTY_RECT
    private var workFilter: TextInputWidget? = null
    private var workCoordinates: List<TextInputWidget> = emptyList()
    private var editingVertices = false
    private var fillingCoordinates = false
    private var workReach = WorkSettings.MiningReach.ADAPTIVE
    private var workMode = WorkSettings.Mode.FARMING
    private var workRepeat = true
    private var workHarvest = true
    private var workReplant = true
    private var workDenyList = false
    private var workFirst: BlockPos? = null
    private var workLast: BlockPos? = null
    private var workInput: BlockPos? = null
    private var workOutput: BlockPos? = null
    private var pickingWorkPoint: String? = null
    private var workError = ""

    override fun onInit() {
        layout = null
        updateLayout()
        root.apply {
            overlaySurface = add("wide_area_interference_overlay", OverlaySurface()) {
                lp {
                    matchParent()
                }
            }

            workFilter = textBox(4096, "work_filter") {
                textSize = bodyFontSize
                background = null
                hint = "minecraft:iron_ore, #minecraft:logs"

                setClearWhenEnter(false)
            }

            workCoordinates = List(6) { index ->
                textBox(12, "work_coordinate_$index") {
                    background = null

                    setClearWhenEnter(false)
                    setOnTextChanged { if (!fillingCoordinates) applyVertexFields() }
                }
            }
        }

        WorkOrderClientState.clear()
        WideAreaInterferenceClientState.open()
        layout = null
        updateLayout()
    }

    private data class LayoutKey(
        val width: Int,
        val height: Int,
        val workOpen: Boolean,
        val panelVisible: Boolean,
        val page: Int,
        val editing: Boolean
    )

    private fun workPanelVisible(): Boolean {
        return workOpen && WideAreaInterferenceClientState.isRtsView() &&
                armedAction == null && pickingWorkPoint == null && dragMode != DragMode.RESIZE &&
                dragMode != DragMode.HIDE
    }

    private fun updateLayout() {
        val next = LayoutKey(width, height, workOpen, workPanelVisible(), workPage, editingVertices)
        if (next == layout) return
        layout = next
        uiScale = Math.min(width / DESIGN_WIDTH, height / DESIGN_HEIGHT).coerceIn(0.65f, 1.35f)
        bodyFontSize = SkillTypography.clampedFontSize(SkillGuiTokens.FONT_BODY, uiScale, 7.0f)
        captionFontSize =
            SkillTypography.clampedFontSize(SkillGuiTokens.FONT_CAPTION, uiScale, SkillGuiTokens.FONT_MIN_READABLE)
        headingFontSize = SkillTypography.clampedFontSize(SkillGuiTokens.FONT_HEADING, uiScale, 7.75f)
        gap = scaled(4.0f)
        inset = scaled(8.0f)
        headerHeight = scaled(22.0f)
        rowHeight = Math.max(
            scaled(22.0f), 4 + kotlin.math.ceil(
                TextWidget.getTextHeight("Ag", bodyFontSize) +
                        TextWidget.getTextHeight("Ag", captionFontSize)
            ).toInt()
        )
        val actionHeight = scaled(20.0f)
        rosterFooterHeight = scaled(17.0f)
        controlsFooterHeight = scaled(16.0f)
        controlsHeaderHeight = scaled(19.0f)

        val margin = scaled(8.0f)
        val outerWidth = Math.max(1, width - margin * 2)
        val outerHeight = Math.max(1, height - margin * 2)
        panel = Rect((width - outerWidth) / 2, (height - outerHeight) / 2, outerWidth, outerHeight)
        val contentY = panel.y + headerHeight
        val contentHeight = Math.max(1, panel.height - headerHeight)
        var rosterWidth = Math.round(outerWidth * 0.165f).coerceIn(scaled(132.0f), scaled(180.0f))
        rosterWidth = roleStripWidth().coerceIn(rosterWidth, Math.max(rosterWidth, outerWidth / 3))
        val minRosterWidth = Math.min(rosterWidth, scaled(84.0f))
        rosterWidth = (outerWidth - scaled(180.0f)).coerceIn(minRosterWidth, rosterWidth)
        roster = Rect(panel.x, contentY, rosterWidth, contentHeight)
        val rightX = roster.right() + gap
        val rightWidth = Math.max(1, panel.right() - rightX)
        val actionColumns = calculateActionColumns(rightWidth)
        val actionRows = (OPERATION_LABELS.size + actionColumns - 1) / actionColumns
        val controlsHeight = controlsHeaderHeight +
                actionRows * actionHeight + Math.max(0, actionRows - 1) * gap +
                controlsFooterHeight
        display = Rect(
            rightX, contentY, rightWidth,
            Math.max(1, contentHeight - controlsHeight - gap)
        )
        controls = Rect(rightX, display.bottom() + gap, rightWidth, controlsHeight)

        val selectAllWidth = (Math.round(
            TextWidget.getTextWidth(
                Component.translatable("screen.academy.wide_area_interference.select_all").string,
                bodyFontSize
            )
        ) + scaled(12.0f)).coerceIn(scaled(34.0f), Math.max(scaled(34.0f), roster.width / 2))
        selectAllButton = Rect(
            roster.right() - inset - selectAllWidth,
            roster.y + scaled(3.0f),
            selectAllWidth,
            scaled(16.0f)
        )
        val switchWidth = (Math.round(
            Math.max(
                TextWidget.getTextWidth(
                    Component.translatable(
                        "screen.academy.wide_area_interference.switch.target"
                    ).string, bodyFontSize
                ),
                TextWidget.getTextWidth(
                    Component.translatable(
                        "screen.academy.wide_area_interference.switch.rts"
                    ).string, bodyFontSize
                )
            )
        ) + scaled(14.0f)).coerceIn(scaled(72.0f), Math.max(scaled(72.0f), display.width / 2))
        viewModeButton = Rect(
            display.x + scaled(5.0f),
            display.y + scaled(5.0f),
            switchWidth,
            scaled(18.0f)
        )

        val actionY = controls.y + controlsHeaderHeight
        val available = Math.max(1, controls.width - inset * 2)
        actionButtons = Array(OPERATION_LABELS.size) { EMPTY_RECT }
        for (index in actionButtons.indices) {
            val column = index % actionColumns
            val row = index / actionColumns
            val x = controls.x + inset + distributedStart(available, actionColumns, column)
            val nextX = controls.x + inset + distributedStart(available, actionColumns, column + 1)
            actionButtons[index] = Rect(
                x,
                actionY + row * (actionHeight + gap),
                Math.max(1, nextX - x - (if (column == actionColumns - 1) 0 else gap)),
                actionHeight
            )
        }

        val maxWorkWidth = scaled(250f)
        val minWorkWidth = Math.min(maxWorkWidth, scaled(160f))
        val workWidth = (display.width / 2).coerceIn(minWorkWidth, maxWorkWidth)
        val workTop = display.y + (panel.bottom() - display.y - gap - scaled(230f)).coerceIn(0, scaled(30f))
        val maxWorkHeight = panel.bottom() - workTop - gap
        val minWorkHeight = Math.min(maxWorkHeight, scaled(230f))
        val workHeight = (display.height - scaled(34f)).coerceIn(minWorkHeight, maxWorkHeight)
        workPanel = Rect(display.right() - workWidth - gap, workTop, workWidth, Math.max(1, workHeight))

        val viewportRight = if (workOpen) workPanel.x - gap else display.right()
        WideAreaInterferenceClientState.setViewportCenter(
            (display.x + viewportRight) / 2.0,
            display.y + display.height / 2.0, width.toDouble(), height.toDouble()
        )
        workFilter?.apply {
            lp {
                size((workPanel.width - inset * 2).toFloat(), scaled(22f).toFloat())
                marginLeft((workPanel.x + inset).toFloat())
                marginTop((workPanel.y + scaled(80f)).toFloat())
            }

            val editable = next.panelVisible && workPage == 3
            visibility = if (editable) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            isEnabled = editable
            if (!editable) isFocused = false
            textSize = bodyFontSize
        }

        workCoordinates.forEachIndexed { index, field ->
            val bounds = coordinateBounds(index)
            val editable = next.panelVisible && workPage == 1 && editingVertices

            field.apply {
                lp {
                    size(bounds.width.toFloat(), bounds.height.toFloat())
                    marginLeft(bounds.x.toFloat())
                    marginTop(bounds.y.toFloat())
                }

                visibility = if (editable) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
                isEnabled = editable
                if (!editable) isFocused = false
                textSize = bodyFontSize
            }
        }
    }

    private fun roleStripWidth(): Int {
        val roles = MentalRosterRole.entries
        var filterWidth = TextWidget.getTextWidth(roleLabel("all").string, captionFontSize)
        var assignWidth = 0f
        for (role in roles) {
            val label = roleLabel(role.id())
            val assign = Component.translatable("screen.academy.wide_area_interference.role.assign", label)
            filterWidth = Math.max(filterWidth, TextWidget.getTextWidth(label.string, captionFontSize))
            assignWidth = Math.max(assignWidth, TextWidget.getTextWidth(assign.string, captionFontSize))
        }
        return 4 + Math.max(
            (roles.size + 1) * (4 + kotlin.math.ceil(filterWidth).toInt()),
            roles.size * (4 + kotlin.math.ceil(assignWidth).toInt())
        )
    }

    private fun calculateActionColumns(controlsWidth: Int): Int {
        var minimumWidth = scaled(52.0f)
        for (key in OPERATION_LABELS) {
            minimumWidth = Math.max(
                minimumWidth,
                Math.round(
                    TextWidget.getTextWidth(
                        Component.translatable(key).string, bodyFontSize
                    )
                ) + scaled(18.0f)
            )
        }
        val available = Math.max(1, controlsWidth - inset * 2)
        if (available >= minimumWidth * OPERATION_LABELS.size + gap * (OPERATION_LABELS.size - 1)) return OPERATION_LABELS.size
        if (available >= minimumWidth * 3 + gap * 2) return 3
        return 2
    }

    private fun distributedStart(available: Int, columns: Int, column: Int): Int {
        val gapWidth = gap * Math.max(0, columns - 1)
        val contentWidth = Math.max(columns, available - gapWidth)
        return column * contentWidth / columns + Math.min(column, columns - 1) * gap
    }

    private fun scaled(designPixels: Float): Int = Math.max(1, Math.round(designPixels * uiScale))

    fun updateCamera(seconds: Double) {
        if (dragMode != DragMode.NONE || hasFocusedWorkInput() || !minecraft.isWindowActive) return
        fun axis(positive: Boolean, negative: Boolean) =
            (if (positive) 1.0 else 0.0) - (if (negative) 1.0 else 0.0)
        WideAreaInterferenceClientState.move(
            axis(movementKeys[0], movementKeys[1]),
            axis(movementKeys[3], movementKeys[2]),
            axis(turnKeys[1], turnKeys[0]),
            if (controlDown()) 0.0 else axis(zoomKeys[1], zoomKeys[0]),
            seconds
        )
    }

    private fun releaseCameraKeys() {
        movementKeys.fill(false)
        zoomKeys.fill(false)
        turnKeys.fill(false)
    }

    override fun tick() {
        super.tick()
        if (!minecraft.isWindowActive) releaseCameraKeys()
        WideAreaInterferenceClientState.tick()

        val entries = MentaloutRosterClientState.snapshot().entries()
        val rosterIds = MentaloutRosterClientState.controlledIds()
        selectedTargets.retainAll(rosterIds)
        viewedTargets.retainAll(rosterIds)
        if (pendingSelection.isNotEmpty() && --enrollmentTimeout <= 0) pendingSelection.clear()
        val iterator = pendingSelection.iterator()
        while (iterator.hasNext()) {
            val id = iterator.next()
            if (rosterIds.contains(id)) {
                selectedTargets.add(id)
                iterator.remove()
            }
        }
        syncViewedTargets(entries)
        if (workOpen && (queriedSelection != selectedTargets || ++workQueryTicks >= 40)) {
            if (queriedSelection != selectedTargets) WorkOrderClientState.clear()
            queriedSelection = selectedTargets.toSet()
            workQueryTicks = 0
            issue(WideAreaInterference.Action.QUERY_WORK, BlockPos.ZERO, BlockPos.ZERO, null)
        }
    }

    private fun syncViewedTargets(entries: List<MentaloutRosterClientState.Entry>) {
        WideAreaInterferenceClientState.setViewedTargets(
            entries.asSequence().filter { it.targetUuid() in viewedTargets }
                .take(WideAreaInterferenceClientState.MAX_TARGET_VIEWS).toList()
        )
    }

    private fun selectionBounds(): AABB? {
        val first = regionFirst ?: return null
        val last = regionLast ?: return null
        return WorkSelection.bounds(first, last, regionHeight, regionVerticalOffset)
    }

    private fun syncWorldState() {
        if (dragMode == DragMode.SELECT && !isClick()) {
            val preview = if (additiveSelection) HashSet(selectedTargets) else HashSet<UUID>()
            for (entity in marqueeEntities()) {
                if (subtractSelection) preview.remove(entity.uuid)
                else preview.add(entity.uuid)
            }
            WideAreaInterferenceClientState.setSelectedTargets(preview)
        } else {
            WideAreaInterferenceClientState.setSelectedTargets(selectedTargets)
        }
        val first = workFirst
        val last = workLast
        val bounds = when {
            dragMode == DragMode.HIDE || dragMode == DragMode.REGION -> selectionBounds()
            workOpen && first != null && last != null -> AABB(
                first.x.toDouble(), first.y.toDouble(), first.z.toDouble(),
                last.x + 1.0, last.y + 1.0, last.z + 1.0
            )

            else -> null
        }
        WideAreaInterferenceClientState.setSelectionPreview(bounds)
    }

    private fun updateSelectionEnd(x: Double, y: Double) {
        if (dragMode != DragMode.REGION && dragMode != DragMode.HIDE) return
        val first = regionFirst ?: return
        val point = WorkSelection.intersectHorizontal(
            minecraft.gameRenderer.mainCamera().position(),
            rayDirection(x, y), selectionPlaneY
        )
        if (point != null) {
            regionLast = RtsWorkBox.corner(first, point, dragMode == DragMode.HIDE)
            regionHeight = Math.min(regionHeight, maxRegionHeight())
            clampRegionVerticalOffset()
        }
    }

    private fun maxRegionHeight(): Int {
        if (dragMode == DragMode.HIDE) return 32
        val sizes = regionDimensions()
        return Math.min(BlockWorkRegion.MAX_AXIS_LENGTH, BlockWorkRegion.MAX_VOLUME / (sizes[0] * sizes[2]))
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {}

    override fun extractRenderState(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        a: Float
    ) {
        updateLayout()
        syncWorldState()
        if (WideAreaInterferenceClientState.isTargetView()) renderPlayerBackground(graphics)
        graphics.fill(panel.x, panel.y, panel.right(), panel.bottom(), 0x26000000)
        if (WideAreaInterferenceClientState.isTargetView()) {
            graphics.fill(display.x, display.y, display.right(), display.bottom(), 0xFF000000.toInt())
            renderTargetGridImages(graphics)
        }
        overlaySurface?.invalidate()
        super.extractRenderState(graphics, mouseX, mouseY, a)
    }

    private inner class OverlaySurface : AbstractWidget() {
        override fun renderInternal(context: Canvas) {
            super.renderInternal(context)
            val window = minecraft.window
            val mouseX = Math.round(minecraft.mouseHandler.getScaledXPos(window)).toInt()
            val mouseY = Math.round(minecraft.mouseHandler.getScaledYPos(window)).toInt()
            renderOverlay(ProgramUiGraphics(context), mouseX, mouseY)
        }
    }

    private fun renderOverlay(graphics: ProgramUiGraphics, mouseX: Int, mouseY: Int) {
        hoverText = null
        graphics.fill(roster.x, roster.y, roster.right(), roster.bottom(), PANEL)
        graphics.fill(controls.x, controls.y, controls.right(), controls.bottom(), PANEL)
        graphics.fill(panel.x, panel.y, panel.right(), panel.y + headerHeight, PANEL_SOFT)
        SkillChromeDraw.drawTerminalFrame(graphics, panel.x, panel.y, panel.width, panel.height, 0x00000000)
        SkillChromeDraw.strokeRectExact(
            graphics,
            display.x,
            display.y,
            display.width,
            display.height,
            SkillGuiTokens.BORDER_OUTER
        )
        graphics.fill(roster.right(), roster.y, roster.right() + 1, roster.bottom(), SkillGuiTokens.DIVIDER_INNER)
        graphics.fill(controls.x, controls.y, controls.right(), controls.y + 1, SkillGuiTokens.DIVIDER_INNER)
        SkillChromeDraw.drawTitleAccentTick(
            graphics,
            panel.x + inset,
            panel.y + Math.max(3, (headerHeight - 10) / 2),
            10,
            SELECTION
        )
        graphics.fill(
            panel.x + inset, panel.y + headerHeight - 1,
            panel.right() - inset, panel.y + headerHeight, SkillGuiTokens.DIVIDER_STRONG
        )
        centeredText(
            graphics, title.string, panel.x + panel.width / 2.0f,
            panel.y + centeredTextY(headerHeight, headingFontSize), PRIMARY,
            headingFontSize, panel.width - inset * 2
        )

        if (WideAreaInterferenceClientState.isTargetView()) renderTargetGridOverlay(graphics)
        renderRoster(graphics, mouseX, mouseY)
        renderDisplayOverlay(graphics, mouseX, mouseY)
        renderControls(graphics, mouseX, mouseY)
        if (workPanelVisible()) renderWorkPanel(graphics, mouseX, mouseY)
        if (pickingWorkPoint != null) {
            text(
                graphics, workText("pick_container"), display.x + inset, display.bottom() - scaled(14f),
                PRIMARY, bodyFontSize, display.width - inset * 2
            )
        }
        if (hoverText != null && dragMode == DragMode.NONE) renderHoverText(graphics, mouseX, mouseY)
    }

    private fun renderHoverText(graphics: ProgramUiGraphics, mouseX: Int, mouseY: Int) {
        val lines = ProgramUiGraphics.wrap(hoverText, (width - 16).coerceIn(1, scaled(310f)).toFloat(), bodyFontSize)
        val lineHeight = kotlin.math.ceil(TextWidget.getTextHeight("Ag", bodyFontSize)).toInt() + 2
        val w = (lines.maxOfOrNull { kotlin.math.ceil(TextWidget.getTextWidth(it, bodyFontSize)).toInt() } ?: 0) + 10
        val h = lineHeight * lines.size + 4
        val x = (mouseX + 8).coerceIn(2, Math.max(2, width - w - 2))
        val y = if (mouseY + h + 10 > height) Math.max(2, mouseY - h - 5) else mouseY + 8
        graphics.fill(x, y, x + w, y + h, 0xDA101214.toInt())
        for (i in lines.indices) {
            text(graphics, lines[i], x + 5, y + 2 + i * lineHeight, PRIMARY, bodyFontSize, w - 10)
        }
    }

    private fun renderRoster(graphics: ProgramUiGraphics, mouseX: Int, mouseY: Int) {
        if (roster.contains(mouseX, mouseY)) {
            if (mouseY < roster.y + headerHeight) {
                hoverText = Component.translatable("screen.academy.wide_area_interference.roster").string
            } else if (mouseY >= roster.bottom() - rosterFooterHeight) {
                hoverText = Component.translatable(
                    "screen.academy.wide_area_interference.selected",
                    selectedTargets.size
                ).string
            }
        }
        text(
            graphics,
            Component.translatable("screen.academy.wide_area_interference.roster").string,
            roster.x + scaled(5.0f),
            roster.y + centeredTextY(headerHeight, bodyFontSize),
            PRIMARY,
            bodyFontSize,
            Math.max(1, selectAllButton.x - roster.x - scaled(8.0f))
        )
        button(
            graphics, selectAllButton,
            Component.translatable("screen.academy.wide_area_interference.select_all"),
            mouseX, mouseY, true, false
        )
        val entries = visibleRoster()
        renderRoleControls(graphics, mouseX, mouseY)
        val listTop = rosterListTop()
        val listBottom = roster.bottom() - rosterFooterHeight
        val visible = rosterVisibleRows()
        rosterScroll = Mth.clamp(rosterScroll, 0, maxRosterScroll(entries.size))
        graphics.enableScissor(roster.x + 2, listTop, roster.right() - 2, listBottom)
        if (entries.isEmpty()) {
            wrappedText(
                graphics,
                Component.translatable("screen.academy.wide_area_interference.roster.empty").string,
                roster.x + inset,
                listTop + inset,
                captionFontSize,
                roster.width - inset * 2,
                scaled(8.0f)
            )
        }
        for (visualRow in 0 until minOf(visible, entries.size - rosterScroll)) {
            val entry = entries[rosterScroll + visualRow]
            val bounds = rowBounds(visualRow)
            val selected = selectedTargets.contains(entry.targetUuid())
            val hover = bounds.contains(mouseX, mouseY)
            graphics.fill(
                bounds.x, bounds.y, bounds.right(), bounds.bottom(),
                if (selected) ROW_SELECTED else if (hover) ROW_HOVER else ROW
            )
            if (selected) graphics.fill(bounds.x, bounds.y, bounds.x + 2, bounds.bottom(), SELECTION)
            val remove = removeButton(bounds)
            val eye = eyeButton(bounds)
            val textRight = eye.x - 3
            val nameWidth = Math.max(4, textRight - bounds.x - 7)
            text(
                graphics,
                ProgramUiGraphics.fit(entry.displayName(), nameWidth.toFloat(), bodyFontSize),
                bounds.x + scaled(4.0f),
                bounds.y + 1,
                if (selected) PRIMARY else SECONDARY,
                bodyFontSize,
                nameWidth
            )
            val coordinates = "[" + entry.blockX() + ", " + entry.blockY() + ", " + entry.blockZ() + "]"
            val status = statusText(entry)
            val detail = coordinates + (if (status.isEmpty()) "" else "  " + status)
            if (hover) hoverText = entry.displayName() + "\n" + detail
            text(
                graphics,
                ProgramUiGraphics.fit(detail, nameWidth.toFloat(), captionFontSize),
                bounds.x + scaled(4.0f),
                bounds.y + bounds.height - 1 - Math.round(TextWidget.getTextHeight("Ag", captionFontSize)),
                if (entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION)) CONTROLLED else 0x99FFFFFF.toInt(),
                captionFontSize,
                nameWidth
            )
            iconButton(graphics, eye, "◉", mouseX, mouseY, viewedTargets.contains(entry.targetUuid()))
            iconButton(graphics, remove, "×", mouseX, mouseY, false)
        }
        graphics.disableScissor()
        text(
            graphics,
            Component.translatable(
                "screen.academy.wide_area_interference.selected", selectedTargets.size
            ).string,
            roster.x + scaled(5.0f),
            roster.bottom() - rosterFooterHeight + centeredTextY(rosterFooterHeight, captionFontSize),
            SECONDARY,
            captionFontSize,
            roster.width - scaled(10.0f)
        )
    }

    private fun renderRoleControls(graphics: ProgramUiGraphics, mouseX: Int, mouseY: Int) {
        val roles = MentalRosterRole.entries
        for (index in 0..roles.size) {
            val label = if (index == 0) "all" else roles[index - 1].id()
            button(
                graphics, roleBounds(index, roles.size + 1, 0), roleLabel(label),
                mouseX, mouseY, true, rosterFilter == index
            )
        }
        for (role in roles) {
            button(
                graphics, roleBounds(role.ordinal, roles.size, 1),
                Component.translatable("screen.academy.wide_area_interference.role.assign", roleLabel(role.id())),
                mouseX, mouseY, selectedTargets.isNotEmpty(), false
            )
        }
    }

    private fun roleLabel(id: String): Component =
        Component.translatable("screen.academy.wide_area_interference.role." + id)

    private fun roleBounds(index: Int, count: Int, row: Int): Rect {
        val space = roster.width - 4
        val start = space * index / count
        return Rect(
            roster.x + 2 + start, roster.y + headerHeight + row * scaled(15f),
            space * (index + 1) / count - start - 1, scaled(14f)
        )
    }

    private fun rosterListTop(): Int = roster.y + headerHeight + 2 * scaled(15f) + 2

    private fun visibleRoster(): List<MentaloutRosterClientState.Entry> {
        val entries = MentaloutRosterClientState.snapshot().entries()
        if (rosterFilter == 0) return entries
        val role = MentalRosterRole.entries[rosterFilter - 1]
        return entries.filter { MentalRosterRole.fromRosterFlags(it.flags()) == role }
    }

    private fun clickRoleControls(x: Double, y: Double): Boolean {
        val roles = MentalRosterRole.entries
        for (index in 0..roles.size) {
            if (!roleBounds(index, roles.size + 1, 0).contains(x, y)) continue
            rosterFilter = index
            rosterScroll = 0
            selectedTargets.clear()
            pendingSelection.clear()
            return true
        }
        for (role in roles) {
            if (!roleBounds(role.ordinal, roles.size, 1).contains(x, y)) continue
            if (selectedTargets.isNotEmpty()) {
                val action = when (role) {
                    MentalRosterRole.GENERAL -> WideAreaInterference.Action.ROLE_GENERAL
                    MentalRosterRole.WORK -> WideAreaInterference.Action.ROLE_WORK
                    MentalRosterRole.COMBAT -> WideAreaInterference.Action.ROLE_COMBAT
                    MentalRosterRole.GUARD -> WideAreaInterference.Action.ROLE_GUARD
                }
                issue(action, BlockPos.ZERO, BlockPos.ZERO, null, selectedTargets.toList())
            }
            return true
        }
        return false
    }

    private fun statusText(entry: MentaloutRosterClientState.Entry): String {
        val values = ArrayList<String>(3)
        if (entry.hasFlag(MentaloutRosterClientState.FLAG_IMPRESSION)) {
            values.add(Component.translatable("screen.academy.wide_area_interference.status.impression").string)
        }
        if (entry.hasFlag(MentaloutRosterClientState.FLAG_STUPOR)) {
            values.add(Component.translatable("screen.academy.wide_area_interference.status.stupor").string)
        }
        if (entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION)) {
            values.add(Component.translatable("screen.academy.wide_area_interference.status.misidentification").string)
        }
        return values.joinToString("/")
    }

    private fun renderTargetGridImages(graphics: GuiGraphicsExtractor) {
        for (target in targetTiles()) {
            val tile = target.bounds
            val texture = WideAreaInterferenceClientState.targetFrame(target.targetId)
            if (texture != null) {
                graphics.innerBlit(
                    Render.RenderPipelines.IMAGE_OPAQUE,
                    texture,
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                    tile.x, tile.y, tile.right(), tile.bottom(),
                    0.0f, 1.0f, 1.0f, 0.0f, -1
                )
            } else {
                graphics.fill(tile.x, tile.y, tile.right(), tile.bottom(), 0xD0000000.toInt())
            }
        }
    }

    private fun renderTargetGridOverlay(graphics: ProgramUiGraphics) {
        val labelHeight = scaled(14.0f)
        for (target in targetTiles()) {
            val tile = target.bounds
            border(graphics, tile, 0x99FFFFFF.toInt())
            val entry = findEntry(target.targetId)
            if (entry == null) continue
            graphics.fill(
                tile.x + 1, tile.bottom() - labelHeight,
                tile.right() - 1, tile.bottom() - 1, 0xA0000000.toInt()
            )
            text(
                graphics,
                entry.displayName(),
                tile.x + scaled(3.0f),
                tile.bottom() - labelHeight + centeredTextY(labelHeight, captionFontSize),
                PRIMARY,
                captionFontSize,
                tile.width - scaled(6.0f)
            )
        }
    }

    private fun targetTiles(): List<TargetTile> {
        val ids = WideAreaInterferenceClientState.viewedTargets()
        if (ids.isEmpty()) return emptyList()
        val count = ids.size
        val columns = if (count == 1) 1 else if (count <= 4) 2 else 3
        val rows = (count + columns - 1) / columns
        val tileWidth = display.width / columns
        val tileHeight = display.height / rows
        val tiles = ArrayList<TargetTile>(count)
        for (index in 0 until count) {
            val column = index % columns
            val row = index / columns
            val tile = Rect(
                display.x + column * tileWidth,
                display.y + row * tileHeight,
                if (column == columns - 1) display.right() - display.x - column * tileWidth else tileWidth,
                if (row == rows - 1) display.bottom() - display.y - row * tileHeight else tileHeight
            )
            tiles.add(TargetTile(ids[index], tile))
        }
        return tiles.toList()
    }

    private fun renderPlayerBackground(graphics: GuiGraphicsExtractor) {
        graphics.fill(0, 0, width, height, 0xFF000000.toInt())
        val texture = WideAreaInterferenceClientState.playerFrame()
        if (texture == null) return
        graphics.innerBlit(
            Render.RenderPipelines.IMAGE_OPAQUE,
            texture,
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
            0, 0, width, height,
            0.0f, 1.0f, 1.0f, 0.0f, -1
        )
    }

    private fun renderDisplayOverlay(graphics: ProgramUiGraphics, mouseX: Int, mouseY: Int) {
        val canSwitch = WideAreaInterferenceClientState.hasTargetViews()
        val key =
            if (WideAreaInterferenceClientState.isRtsView()) "screen.academy.wide_area_interference.switch.target" else "screen.academy.wide_area_interference.switch.rts"
        button(
            graphics, viewModeButton, Component.translatable(key), mouseX, mouseY,
            canSwitch || WideAreaInterferenceClientState.isTargetView(),
            WideAreaInterferenceClientState.isTargetView()
        )
        val modeKey =
            if (WideAreaInterferenceClientState.isRtsView()) "screen.academy.wide_area_interference.mode.god" else "screen.academy.wide_area_interference.mode.target"
        val mode = Component.translatable(modeKey).string
        val modeWidth = (display.width / 3).coerceIn(1, Math.round(TextWidget.getTextWidth(mode, captionFontSize)))
        text(
            graphics,
            mode,
            display.right() - inset - modeWidth,
            display.y + scaled(10.0f),
            SECONDARY,
            captionFontSize,
            modeWidth
        )
        if (armedAction != null) {
            val prompt = if (armedAction == WideAreaInterference.Action.GATHER ||
                armedAction == WideAreaInterference.Action.FARM || armedAction == WideAreaInterference.Action.WORK
            ) Component.translatable(
                "screen.academy.wide_area_interference.drag_region",
                regionHeight
            ) else Component.translatable("screen.academy.wide_area_interference.place_target")
            centeredText(
                graphics,
                prompt.string,
                display.x + display.width / 2.0f,
                display.bottom() - scaled(13.0f),
                PRIMARY,
                bodyFontSize,
                display.width - inset * 2
            )
        }
        if (dragMode == DragMode.SELECT && !isClick()) {
            val marquee = normalizedDrag()
            graphics.fill(marquee.x, marquee.y, marquee.right(), marquee.bottom(), 0x24FFFFFF)
            border(graphics, marquee, if (subtractSelection) CONTROLLED else PRIMARY)
        }
        if ((dragMode == DragMode.REGION || dragMode == DragMode.HIDE) &&
            regionFirst != null && regionLast != null
        ) {
            val sizes = regionDimensions()
            centeredText(
                graphics,
                sizes.joinToString(" × "),
                display.x + display.width / 2.0f,
                display.bottom() - scaled(25.0f),
                PRIMARY,
                bodyFontSize,
                display.width - inset * 2
            )
        }
        if (editableWorkBox()) renderHandles(graphics, mouseX, mouseY)
    }

    private fun workText(key: String): String =
        Component.translatable("screen.academy.wide_area_interference.work." + key).string

    private data class WorkButton(val bounds: Rect, val label: String, val action: Runnable)

    private fun workButtons(): List<WorkButton> {
        val buttons = ArrayList<WorkButton>()
        val names = arrayOf("mode", "range", "tasks", "filter")
        val tabWidth = (workPanel.width - inset * 2) / 4
        for (i in 0 until 4) {
            val page = i
            buttons.add(
                WorkButton(
                    Rect(
                        workPanel.x + inset + i * tabWidth,
                        workPanel.y + scaled(23f), tabWidth - gap, scaled(18f)
                    ), workText(names[i])
                ) { workPage = page })
        }
        var y = workPanel.y + scaled(47f)
        val row = scaled(23f)
        if (workPage == 0) {
            for (mode in WorkSettings.Mode.entries) {
                if (mode.supplyOrder()) continue
                val value = mode
                buttons.add(
                    workButton(
                        y,
                        (if (workMode == mode) "> " else "") + workText("mode." + mode.name.lowercase())
                    ) { workMode = value })
                y += row
            }
            val top = workPanel.y + scaled(47f)
            val bottom = workPanel.bottom() - scaled(85f)
            val scroll = workScroll * row
            for (i in buttons.size - 1 downTo 4) {
                val entry = buttons[i]
                val bounds = Rect(entry.bounds.x, entry.bounds.y - scroll, entry.bounds.width, entry.bounds.height)
                if (bounds.y < top || bounds.bottom() > bottom) buttons.removeAt(i)
                else buttons.set(i, WorkButton(bounds, entry.label, entry.action))
            }
        } else if (workPage == 1) {
            if (editingVertices) {
                buttons.add(workButton(y, workText("back_to_range")) {
                    editingVertices = false; blurWorkInputs(); fillVertexFields(); workError = ""
                })
                for (i in workCoordinates.indices) {
                    val index = i
                    val bounds = coordinateBounds(i)
                    buttons.add(
                        WorkButton(
                            Rect(bounds.right() + 1, bounds.y, scaled(16f), scaled(9f)),
                            "+"
                        ) { stepVertex(index, 1) })
                    buttons.add(
                        WorkButton(
                            Rect(bounds.right() + 1, bounds.y + scaled(10f), scaled(16f), scaled(9f)),
                            "−"
                        ) { stepVertex(index, -1) })
                }
            } else {
                val half = (workPanel.width - inset * 2 - gap) / 2
                buttons.add(
                    WorkButton(
                        Rect(workPanel.x + inset, y, half, scaled(19f)),
                        workText("redraw")
                    ) { armedAction = WideAreaInterference.Action.WORK; pickingWorkPoint = null })
                buttons.add(
                    WorkButton(
                        Rect(workPanel.x + inset + half + gap, y, half, scaled(19f)),
                        workText("edit_vertices")
                    ) { editingVertices = true; fillVertexFields() })
                buttons.add(workButton(y + row, workText("input") + positionText(workInput)) {
                    pickingWorkPoint = "input"; armedAction = null
                })
                buttons.add(workButton(y + row * 2, workText("output") + positionText(workOutput)) {
                    pickingWorkPoint = "output"; armedAction = null
                })
                buttons.add(workButton(y + row * 3, workText("clear_points")) { workInput = null; workOutput = null })
            }
        } else if (workPage == 2) {
            buttons.add(workButton(y, check(workRepeat) + workText("repeat")) { workRepeat = !workRepeat })
            buttons.add(workButton(y + row, check(workHarvest) + workText("harvest")) { workHarvest = !workHarvest })
            if (workMode == WorkSettings.Mode.FARMING) buttons.add(
                workButton(
                    y + row * 2,
                    check(workReplant) + workText("replant")
                ) { workReplant = !workReplant })
            else if (!workMode.animals() && workMode != WorkSettings.Mode.COLLECT) {
                buttons.add(workButton(y + row * 2, workText("reach." + workReach.name.lowercase())) {
                    workReach =
                        WorkSettings.MiningReach.entries[(workReach.ordinal + 1) % WorkSettings.MiningReach.entries.size]
                })
            }
        } else {
            buttons.add(workButton(y, workText(if (workDenyList) "deny" else "allow")) { workDenyList = !workDenyList })
        }
        val footer = workPanel.bottom() - scaled(81f)
        buttons.add(workButton(footer, workText("load"), this::loadWorkSettings))
        val half = (workPanel.width - inset * 2 - gap) / 2
        buttons.add(
            WorkButton(
                Rect(workPanel.x + inset, footer + row, half, scaled(19f)),
                workText("start"),
                this::startWork
            )
        )
        buttons.add(
            WorkButton(
                Rect(workPanel.x + inset + half + gap, footer + row, half, scaled(19f)),
                workText("pause")
            ) { issue(WideAreaInterference.Action.PAUSE_WORK, BlockPos.ZERO, BlockPos.ZERO, null) })
        buttons.add(
            WorkButton(
                Rect(workPanel.x + inset, footer + row * 2, half, scaled(19f)),
                workText("resume")
            ) { issue(WideAreaInterference.Action.RESUME_WORK, BlockPos.ZERO, BlockPos.ZERO, null) })
        buttons.add(
            WorkButton(
                Rect(workPanel.x + inset + half + gap, footer + row * 2, half, scaled(19f)),
                workText("cancel")
            ) { issue(WideAreaInterference.Action.CANCEL_WORK, BlockPos.ZERO, BlockPos.ZERO, null) })
        return buttons
    }

    private fun workButton(y: Int, label: String, action: Runnable): WorkButton {
        return WorkButton(Rect(workPanel.x + inset, y, workPanel.width - inset * 2, scaled(19f)), label, action)
    }

    private fun renderWorkPanel(graphics: ProgramUiGraphics, mouseX: Int, mouseY: Int) {
        graphics.fill(workPanel.x, workPanel.y, workPanel.right(), workPanel.bottom(), PANEL)
        graphics.fill(workPanel.x, workPanel.y, workPanel.right(), workPanel.y + 1, PRIMARY)
        text(
            graphics, workText("title") + " / " + selectedTargets.size, workPanel.x + inset,
            workPanel.y + scaled(7f), PRIMARY, headingFontSize, workPanel.width - inset * 2
        )
        for (entry in workButtons()) button(
            graphics,
            entry.bounds,
            Component.literal(entry.label),
            mouseX,
            mouseY,
            true,
            false
        )
        if (workPage == 0) {
            text(
                graphics, workText("scroll_modes"), workPanel.x + inset,
                workPanel.bottom() - scaled(88f), SECONDARY, captionFontSize, workPanel.width - inset * 2
            )
        }
        if (workPage == 2) {
            text(
                graphics, workText("equipment_help"), workPanel.x + inset, workPanel.y + scaled(120f),
                SECONDARY, captionFontSize, workPanel.width - inset * 2
            )
        }
        if (workPage == 1 && editingVertices) {
            for (index in workCoordinates.indices) {
                val bounds = coordinateBounds(index)
                graphics.fill(bounds.x, bounds.y, bounds.right(), bounds.bottom(), ROW)
                text(
                    graphics, (if (index < 3) "A / " else "B / ") + "XYZ"[index % 3], bounds.x,
                    bounds.y - scaled(10f), SECONDARY, captionFontSize, bounds.width
                )
            }
        }
        if (dragMode == DragMode.NONE) WorkOrderClientState.progress().ifPresent { progress ->
            text(
                graphics, Component.translatable(
                    "screen.academy.wide_area_interference.work.progress",
                    progress.completed(), progress.remaining(), progress.blocked()
                ).string,
                display.x + inset, display.bottom() - scaled(28f), SECONDARY, captionFontSize,
                Math.max(1, workPanel.x - display.x - inset)
            )
        }
        if (workPage == 3) {
            graphics.fill(
                workPanel.x + inset, workPanel.y + scaled(80f), workPanel.right() - inset,
                workPanel.y + scaled(102f), ROW
            )
            text(
                graphics, workText("filter_help"), workPanel.x + inset, workPanel.y + scaled(112f),
                SECONDARY, captionFontSize, workPanel.width - inset * 2
            )
        }
        val state = if (selectedTargets.isEmpty()) "none" else WorkOrderClientState.status(selectedTargets.first())
        text(
            graphics, workText("status." + state), workPanel.x + inset,
            workPanel.bottom() - scaled(13f), SECONDARY, captionFontSize, workPanel.width - inset * 2
        )
        if (workPage == 1 && !editingVertices && workFirst != null && workLast != null && workPanel.height >= scaled(
                245f
            )
        ) {
            text(
                graphics, positionText(workFirst) + " →" + positionText(workLast), workPanel.x + inset,
                workPanel.y + scaled(145f), SECONDARY, captionFontSize, workPanel.width - inset * 2
            )
        }
        if (workError.isNotEmpty()) {
            text(
                graphics, workText(workError), display.x + inset,
                display.bottom() - scaled(14f), PRIMARY, bodyFontSize, Math.max(1, workPanel.x - display.x - inset)
            )
        }
    }

    private fun coordinateBounds(index: Int): Rect {
        val cell = (workPanel.width - inset * 2 - gap * 2) / 3
        return Rect(
            workPanel.x + inset + (index % 3) * (cell + gap),
            workPanel.y + scaled(if (index < 3) 82f else 115f), Math.max(1, cell - scaled(17f)), scaled(19f)
        )
    }

    private fun blurWorkInputs() {
        workFilter?.isFocused = false
        for (field in workCoordinates) field.isFocused = false
    }

    private fun fillVertexFields() {
        if (workCoordinates.isEmpty()) return
        fillingCoordinates = true
        try {
            for (index in workCoordinates.indices) {
                val pos = if (index < 3) workFirst else workLast
                val value =
                    if (pos == null) "" else (if (index % 3 == 0) pos.x else if (index % 3 == 1) pos.y else pos.z).toString()
                workCoordinates[index].text = value
            }
        } finally {
            fillingCoordinates = false
        }
    }

    private fun applyVertexFields(): Boolean {
        val level = minecraft.level ?: return false
        if (workCoordinates.isEmpty()) return false
        try {
            val region = WorkSelection.parseVertices(
                level.dimension().identifier(),
                workCoordinates.map { it.text }.toTypedArray(),
                level.minY, level.maxY
            )
            if (!level.worldBorder.isWithinBounds(region.minimum()) ||
                !level.worldBorder.isWithinBounds(region.maximum())
            ) {
                throw IllegalArgumentException("Coordinates outside world border")
            }
            workFirst = region.minimum()
            workLast = region.maximum()
            workError = ""
            syncWorldState()
            return true
        } catch (_: IllegalArgumentException) {
            workError = "invalid_vertices"
            return false
        }
    }

    private fun stepVertex(index: Int, step: Int) {
        try {
            val value = workCoordinates[index].text.trim().toInt()
            workCoordinates[index].text = (Math.addExact(value, step)).toString()
            applyVertexFields()
        } catch (_: IllegalArgumentException) {
            workError = "invalid_vertices"
        } catch (_: ArithmeticException) {
            workError = "invalid_vertices"
        }
    }

    private fun loadWorkSettings() {
        WorkOrderClientState.settings().ifPresent { settings ->
            workMode = settings.mode()
            workRepeat = settings.repeat()
            workHarvest = settings.harvest()
            workReplant = settings.replant()
            workDenyList = settings.denyList()
            workReach = settings.miningReach()
            checkNotNull(workFilter).text = settings.filters().joinToString(", ")
            workInput = settings.input().orElse(null)
            workOutput = settings.output().orElse(null)
            workFirst = WorkOrderClientState.position("first").orElse(null)
            workLast = WorkOrderClientState.position("last").orElse(null)
            fillVertexFields()
        }
    }

    private fun startWork() {
        if (editingVertices && !applyVertexFields()) return
        val first = workFirst
        val last = workLast
        if (first == null || last == null || selectedTargets.isEmpty()) {
            workError = "need_range"
            return
        }
        try {
            val filters = checkNotNull(workFilter).text.split(Regex("[,;\\s]+"))
                .map(String::trim).filter(String::isNotEmpty).distinct()
            val settings = WorkSettings(
                workMode, workRepeat, workHarvest, workReplant, workDenyList,
                filters, Optional.ofNullable(workInput), Optional.ofNullable(workOutput), workReach
            )
            val json = WorkSettings.CODEC.encodeStart(JsonOps.INSTANCE, settings).getOrThrow().toString()
            issue(WideAreaInterference.Action.WORK, first, last, null, selectedTargets.toList(), json)
            workError = ""
            issue(WideAreaInterference.Action.QUERY_WORK, BlockPos.ZERO, BlockPos.ZERO, null)
        } catch (_: RuntimeException) {
            workError = "invalid_filter"
        }
    }

    private fun renderControls(graphics: ProgramUiGraphics, mouseX: Int, mouseY: Int) {
        text(
            graphics,
            Component.translatable("screen.academy.wide_area_interference.operations").string,
            controls.x + inset,
            controls.y + centeredTextY(controlsHeaderHeight, bodyFontSize),
            PRIMARY,
            bodyFontSize,
            controls.width - inset * 2
        )
        val rtsView = WideAreaInterferenceClientState.isRtsView()
        val actions = operationActions()
        for (index in actionButtons.indices) {
            val action = actions[index]
            val enabled =
                rtsView && (selectedTargets.isNotEmpty() || action == WideAreaInterference.Action.WIDE_AREA_EMPOWER)
            button(
                graphics, actionButtons[index], Component.translatable(OPERATION_LABELS[index]),
                mouseX, mouseY, enabled, armedAction == action ||
                        action == WideAreaInterference.Action.WORK && workOpen
            )
            text(
                graphics,
                (index + 1).toString(),
                actionButtons[index].x + scaled(3.0f),
                actionButtons[index].y + centeredTextY(actionButtons[index].height, captionFontSize),
                if (enabled) SECONDARY else DISABLED,
                captionFontSize,
                scaled(8.0f)
            )
        }
        text(
            graphics,
            Component.translatable("screen.academy.wide_area_interference.god_only").string,
            controls.x + inset,
            controls.bottom() - controlsFooterHeight +
                    centeredTextY(controlsFooterHeight, captionFontSize),
            if (WideAreaInterferenceClientState.isRtsView()) SECONDARY else DISABLED,
            captionFontSize,
            controls.width - inset * 2
        )
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        updateLayout()
        val x = e.x()
        val y = e.y()
        if (e.button() == InputConstants.MOUSE_BUTTON_RIGHT &&
            (dragMode != DragMode.NONE || armedAction != null || pickingWorkPoint != null)
        ) {
            cancelGesture()
            return true
        }
        if (workPanelVisible() && workPanel.contains(x, y)) {
            if (e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                if (workPage == 3 && y >= workPanel.y + scaled(80f) && y < workPanel.y + scaled(102f)) {
                    blurWorkInputs()
                    releaseCameraKeys()
                    return super.mouseClicked(e, isDoubleClick)
                }
                if (workPage == 1 && editingVertices) {
                    for (index in workCoordinates.indices) if (coordinateBounds(index).contains(x, y)) {
                        blurWorkInputs()
                        releaseCameraKeys()
                        return super.mouseClicked(e, isDoubleClick)
                    }
                }
                blurWorkInputs()
                for (entry in workButtons()) if (entry.bounds.contains(x, y)) {
                    entry.action.run(); return true
                }
            }
            return true
        }
        blurWorkInputs()
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (clickRoleControls(x, y)) return true
            if (selectAllButton.contains(x, y)) {
                visibleRoster().forEach { entry -> selectedTargets.add(entry.targetUuid()) }
                return true
            }
            val entries = visibleRoster()
            val visualRow = rosterVisualRowAt(entries, x, y)
            if (visualRow >= 0) {
                val entry = entries[rosterScroll + visualRow]
                val bounds = rowBounds(visualRow)
                if (eyeButton(bounds).contains(x, y)) toggleViewed(entry)
                else if (removeButton(bounds).contains(x, y)) release(entry.targetUuid())
                else if (isDoubleClick && WideAreaInterferenceClientState.isRtsView()) {
                    selectedTargets.add(entry.targetUuid())
                    val level = minecraft.level
                    if (level == null) return true
                    val target = level.getEntity(entry.entityId())
                    if (target != null && (target.uuid == entry.targetUuid())) {
                        WideAreaInterferenceClientState.focusTarget(target)
                    }
                } else toggleSelection(entry.targetUuid())
                return true
            }
            if (viewModeButton.contains(x, y)) {
                toggleViewMode()
                return true
            }
            if (WideAreaInterferenceClientState.isRtsView()) {
                val actions = operationActions()
                for (index in actionButtons.indices) {
                    if (actionButtons[index].contains(x, y)) {
                        val action = actions[index]
                        if (selectedTargets.isNotEmpty() || action == WideAreaInterference.Action.WIDE_AREA_EMPOWER) {
                            activateAction(action)
                            return true
                        }
                    }
                }
            }
            if (display.contains(x, y) && WideAreaInterferenceClientState.isRtsView()) {
                if (pickingWorkPoint != null) {
                    val point = raycastBlock(x, y)
                    if (point != null) {
                        if (pickingWorkPoint == "input") workInput = point
                        else workOutput = point
                        pickingWorkPoint = null
                    }
                    return true
                }
                if (altDown()) {
                    regionFirst = raycastBlock(x, y)
                    regionLast = regionFirst
                    regionHeight = 1
                    regionVerticalOffset = 0
                    beginDrag(DragMode.HIDE, x, y)
                    return true
                }
                val face = if (editableWorkBox()) hoveredFace(x, y) else null
                if (face != null) {
                    resizeFace = face
                    beforeResize = RtsWorkBox(checkNotNull(workFirst), checkNotNull(workLast))
                    resizeRemainder = 0.0
                    beginDrag(DragMode.RESIZE, x, y)
                    return true
                }
                val action = armedAction
                if (action == WideAreaInterference.Action.MOVE) {
                    val point = raycastMoveDestination(x, y)
                    if (point != null) issue(action, point, point, null)
                    armedAction = null
                    return true
                }
                if (action == WideAreaInterference.Action.MISIDENTIFICATION) {
                    val target = raycastEntity(x, y)
                    if (target != null) issue(action, BlockPos.ZERO, BlockPos.ZERO, target.uuid)
                    armedAction = null
                    return true
                }
                if (armedAction == WideAreaInterference.Action.GATHER ||
                    armedAction == WideAreaInterference.Action.FARM || armedAction == WideAreaInterference.Action.WORK
                ) {
                    val level = minecraft.level
                    if (level == null) return true
                    regionHeight = 1
                    regionVerticalOffset = 0
                    val first = raycastBlock(x, y)
                    if (minecraft.level !== level) return true
                    regionFirst = first
                    if (armedAction == WideAreaInterference.Action.WORK && workMode == WorkSettings.Mode.FARMING &&
                        first != null && level.getBlockState(first).block !is CropBlock
                    ) {
                        regionFirst = first.above()
                        regionHeight = 2
                    }
                    regionLast = regionFirst
                    if (regionFirst != null) beginDrag(DragMode.REGION, x, y)
                    return true
                }
                additiveSelection = controlDown()
                subtractSelection = additiveSelection && shiftDown()
                regionFirst = null
                regionLast = null
                beginDrag(DragMode.SELECT, x, y)
                return true
            }
        } else if (isPanButton(e) && display.contains(x, y) && WideAreaInterferenceClientState.isRtsView()) {
            if (dragMode != DragMode.NONE || armedAction != null || pickingWorkPoint != null) cancelGesture()
            else if (altDown()) WideAreaInterferenceClientState.clearHiddenBlocks()
            else beginDrag(DragMode.PAN, x, y)
            return true
        }
        return super.mouseClicked(e, isDoubleClick)
    }

    override fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean {
        if (dragMode == DragMode.RESIZE && e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragFace(mouseX, mouseY)
            return true
        }
        if (dragMode == DragMode.PAN && isPanButton(e)) {
            if (e.button() == InputConstants.MOUSE_BUTTON_RIGHT) WideAreaInterferenceClientState.orbit(mouseX, mouseY)
            else WideAreaInterferenceClientState.panFromMouse(mouseX, mouseY)
            return true
        }
        if (dragMode != DragMode.NONE && e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragEndX = e.x().coerceIn(display.x.toDouble(), display.right().toDouble())
            dragEndY = e.y().coerceIn(display.y.toDouble(), display.bottom().toDouble())
            updateSelectionEnd(dragEndX, dragEndY)
            syncWorldState()
            return true
        }
        return super.mouseDragged(e, mouseX, mouseY)
    }

    override fun mouseReleased(e: MouseButtonEvent): Boolean {
        if (dragMode == DragMode.PAN && isPanButton(e)) {
            dragMode = DragMode.NONE
            return true
        }
        if (dragMode != DragMode.NONE && e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragEndX = e.x().coerceIn(display.x.toDouble(), display.right().toDouble())
            dragEndY = e.y().coerceIn(display.y.toDouble(), display.bottom().toDouble())
            updateSelectionEnd(dragEndX, dragEndY)
            val completed = dragMode
            if (completed == DragMode.SELECT) completeWorldSelection()
            else if (completed == DragMode.REGION) completeRegionCommand()
            else if (completed == DragMode.HIDE) {
                val box = selectionBounds()
                if (box != null) {
                    WideAreaInterferenceClientState.hideRegion(
                        BlockPos.containing(box.minX, box.minY, box.minZ),
                        BlockPos.containing(box.maxX - 1, box.maxY - 1, box.maxZ - 1)
                    )
                }
            }
            dragMode = DragMode.NONE
            resizeFace = null
            beforeResize = null
            regionFirst = null
            regionLast = null
            syncWorldState()
            return true
        }
        return super.mouseReleased(e)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (workPanelVisible() && workPanel.contains(mouseX, mouseY)) {
            if (workPage == 0) workScroll = (workScroll - Math.signum(scrollY).toInt()).coerceIn(
                0,
                Math.max(
                    0,
                    WorkSettings.Mode.entries.size - Math.max(1, (workPanel.height - scaled(130f)) / scaled(23f))
                )
            )
            return true
        }
        if (roster.contains(mouseX, mouseY)) {
            rosterScroll = Mth.clamp(
                rosterScroll - Math.signum(scrollY).toInt(),
                0,
                maxRosterScroll(visibleRoster().size)
            )
            return true
        }
        if (display.contains(mouseX, mouseY) && WideAreaInterferenceClientState.isRtsView()) {
            if (dragMode == DragMode.SELECT) return true
            val face = if (editableWorkBox()) hoveredFace(mouseX, mouseY) else null
            val step = Math.signum(scrollY).toInt() * (if (controlDown()) 4 else 1)
            if (face != null || dragMode == DragMode.RESIZE) {
                resizeWorkBox(checkNotNull(resizeFace ?: face), step)
            } else if (dragMode == DragMode.REGION || dragMode == DragMode.HIDE) {
                if (altDown() && dragMode != DragMode.HIDE || shiftDown()) {
                    regionVerticalOffset += step
                } else {
                    regionHeight = (regionHeight + step).coerceIn(1, maxRegionHeight())
                }
                clampRegionVerticalOffset()
            } else if (altDown()) {
                WideAreaInterferenceClientState.elevate(scrollY * 2)
            } else {
                WideAreaInterferenceClientState.zoom(-scrollY)
            }
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun keyPressed(e: KeyEvent): Boolean {
        if (hasFocusedWorkInput()) return super.keyPressed(e)
        if (e.key() == InputConstants.KEY_ESCAPE) {
            if (armedAction != null || pickingWorkPoint != null || dragMode != DragMode.NONE) {
                cancelGesture()
                return true
            }
            if (workOpen) {
                workOpen = false; return true
            }
        }
        if (WideAreaInterferenceClientState.isRtsView()) {
            when (e.key()) {
                InputConstants.KEY_W, InputConstants.KEY_UP -> movementKeys[0] = true
                InputConstants.KEY_S, InputConstants.KEY_DOWN -> movementKeys[1] = true
                InputConstants.KEY_A, InputConstants.KEY_LEFT -> movementKeys[2] = true
                InputConstants.KEY_D, InputConstants.KEY_RIGHT -> movementKeys[3] = true
                InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT -> zoomKeys[0] = true
                InputConstants.KEY_SPACE -> zoomKeys[1] = true
                InputConstants.KEY_HOME -> {
                    val player = minecraft.player
                    if (player != null) WideAreaInterferenceClientState.focus(player.position())
                }

                InputConstants.KEY_F -> {
                    val level = minecraft.level
                    if (level == null) return true
                    selectedTargets.firstNotNullOfOrNull { id ->
                        findEntry(id)?.let { level.getEntity(it.targetUuid()) }
                    }?.let(WideAreaInterferenceClientState::focusTarget)
                }

                InputConstants.KEY_Q -> turnKeys[0] = true
                InputConstants.KEY_E -> turnKeys[1] = true
                InputConstants.KEY_1 -> activateAction(WideAreaInterference.Action.MOVE)
                InputConstants.KEY_2 -> activateAction(WideAreaInterference.Action.MISIDENTIFICATION)
                InputConstants.KEY_3 -> activateAction(WideAreaInterference.Action.STUPOR)
                InputConstants.KEY_4 -> activateAction(WideAreaInterference.Action.IMPRESSION)
                InputConstants.KEY_5 -> activateAction(WideAreaInterference.Action.WORK)
                InputConstants.KEY_6 -> activateAction(WideAreaInterference.Action.COORDINATED_EMPOWER)
                InputConstants.KEY_7 -> activateAction(WideAreaInterference.Action.WIDE_AREA_EMPOWER)
                else -> {
                    return super.keyPressed(e)
                }
            }
            return true
        }
        return super.keyPressed(e)
    }

    override fun keyReleased(e: KeyEvent): Boolean {
        when (e.key()) {
            InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT -> zoomKeys[0] = false
            InputConstants.KEY_SPACE -> zoomKeys[1] = false
            InputConstants.KEY_Q -> turnKeys[0] = false
            InputConstants.KEY_E -> turnKeys[1] = false
            InputConstants.KEY_W, InputConstants.KEY_UP -> movementKeys[0] = false
            InputConstants.KEY_S, InputConstants.KEY_DOWN -> movementKeys[1] = false
            InputConstants.KEY_A, InputConstants.KEY_LEFT -> movementKeys[2] = false
            InputConstants.KEY_D, InputConstants.KEY_RIGHT -> movementKeys[3] = false
            else -> {
                return super.keyReleased(e)
            }
        }
        return true
    }

    private fun cancelGesture() {
        beforeResize?.let { previous ->
            workFirst = previous.first()
            workLast = previous.last()
            fillVertexFields()
            beforeResize = null
        }
        dragMode = DragMode.NONE
        resizeFace = null
        regionFirst = null
        regionLast = null
        armedAction = null
        pickingWorkPoint = null
    }

    private fun hasFocusedWorkInput(): Boolean {
        if (workFilter?.isFocused == true) return true
        for (field in workCoordinates) if (field.isFocused) return true
        return false
    }

    private fun activateAction(action: WideAreaInterference.Action) {
        if (!WideAreaInterferenceClientState.isRtsView()) return
        if (action != WideAreaInterference.Action.WIDE_AREA_EMPOWER && selectedTargets.isEmpty()) return
        if (action == WideAreaInterference.Action.WORK) {
            cancelGesture()
            workOpen = !workOpen
            workError = ""
            if (workOpen) workQueryTicks = 40
            return
        }
        if (action == WideAreaInterference.Action.STUPOR ||
            action == WideAreaInterference.Action.IMPRESSION ||
            action == WideAreaInterference.Action.COORDINATED_EMPOWER ||
            action == WideAreaInterference.Action.WIDE_AREA_EMPOWER
        ) {
            issue(action, BlockPos.ZERO, BlockPos.ZERO, null)
            armedAction = null
        } else {
            armedAction = if (armedAction == action) null else action
        }
    }

    private fun toggleViewMode() {
        SkillSoundClient.playLocal(AddonSkillSounds.WIDE_AREA_INTERFERENCE_GRID)
        cancelGesture()
        releaseCameraKeys()
        workOpen = false
        dragMode = DragMode.NONE
        workFilter?.isFocused = false
        if (WideAreaInterferenceClientState.isTargetView()) WideAreaInterferenceClientState.showRts()
        else WideAreaInterferenceClientState.showTargetViews()
    }

    private fun toggleViewed(entry: MentaloutRosterClientState.Entry) {
        if (!viewedTargets.remove(entry.targetUuid())) {
            if (viewedTargets.size >= WideAreaInterferenceClientState.MAX_TARGET_VIEWS) {
                minecraft.player?.sendOverlayMessage(
                    Component.translatable(
                        "message.academy.wide_area_interference.view_limit"
                    )
                )
                return
            }
            viewedTargets.add(entry.targetUuid())
        }
        syncViewedTargets(MentaloutRosterClientState.snapshot().entries())
    }

    private fun release(targetUuid: UUID) {
        selectedTargets.remove(targetUuid)
        viewedTargets.remove(targetUuid)
        issue(WideAreaInterference.Action.RELEASE, BlockPos.ZERO, BlockPos.ZERO, null, listOf(targetUuid))
    }

    private fun completeRegionCommand() {
        val level = minecraft.level
        val action = armedAction ?: return
        if (level == null) return
        try {
            val bounds = selectionBounds()
            if (bounds == null) return
            val region = WorkSelection.region(level.dimension().identifier(), bounds)
            if (action == WideAreaInterference.Action.WORK) {
                workFirst = region.minimum()
                workLast = region.maximum()
                workPage = 1
                editingVertices = true
                fillVertexFields()
                workError = ""
            } else issue(action, region.minimum(), region.maximum(), null)
        } catch (_: IllegalArgumentException) {
            workError = "invalid_region"
        }
        armedAction = null
        regionFirst = null
        regionLast = null
        regionHeight = 1
        regionVerticalOffset = 0
    }

    private fun editableWorkBox(): Boolean {
        return workOpen && workPage == 1 && workFirst != null && workLast != null &&
                armedAction == null && pickingWorkPoint == null &&
                (dragMode == DragMode.NONE || dragMode == DragMode.RESIZE)
    }

    private fun handlePosition(face: Direction, extra: Int): ScreenPoint? {
        val first = checkNotNull(workFirst)
        val last = checkNotNull(workLast)
        val center = Vec3.atCenterOf(first).add(Vec3.atCenterOf(last)).scale(0.5)
        val corner = if (face.axisDirection == Direction.AxisDirection.POSITIVE) last else first
        val axis = face.axis
        val length = Math.abs(
            axis.choose(
                corner.x + 0.5 - center.x, corner.y + 0.5 - center.y,
                corner.z + 0.5 - center.z
            )
        ) + 0.5
        val point = center.relative(face, length + extra)
        return project(point)
    }

    private fun hoveredFace(x: Double, y: Double): Direction? {
        if (!display.contains(x, y) || workPanelVisible() && workPanel.contains(x, y)) return null
        var result: Direction? = null
        var distance = maxOf(5, scaled(7f)).toDouble()
        for (face in Direction.entries) {
            val point = handlePosition(face, 0)
            if (point == null) continue
            val d = Math.hypot(x - point.x, y - point.y)
            if (d < distance) {
                result = face
                distance = d
            }
        }
        return result
    }

    private fun renderHandles(graphics: ProgramUiGraphics, mouseX: Int, mouseY: Int) {
        val hovered = resizeFace ?: hoveredFace(mouseX.toDouble(), mouseY.toDouble())
        for (face in Direction.entries) {
            val point = handlePosition(face, 0)
            if (point == null || !display.contains(point.x, point.y) ||
                workPanelVisible() && workPanel.contains(point.x, point.y)
            ) continue
            val x = Math.round(point.x).toInt()
            val y = Math.round(point.y).toInt()
            val r = Math.max(2, scaled(3f))
            graphics.fill(x - r - 1, y - r - 1, x + r + 1, y + r + 1, PANEL)
            graphics.fill(x - r, y - r, x + r, y + r, if (face == hovered) SELECTION else PRIMARY)
        }
    }

    private fun dragFace(dx: Double, dy: Double) {
        val face = checkNotNull(resizeFace)
        val start = handlePosition(face, 0)
        val end = handlePosition(face, 1)
        if (start == null || end == null) return
        val x = end.x - start.x
        val y = end.y - start.y
        val pixels = Math.hypot(x, y)
        resizeRemainder += if (pixels < 1) -dy / 8 else (dx * x + dy * y) / (pixels * maxOf(3.0, pixels))
        val step = resizeRemainder.toInt()
        if (step == 0) return
        resizeRemainder -= step
        resizeWorkBox(face, step)
    }

    private fun resizeWorkBox(face: Direction, step: Int) {
        val level = minecraft.level
        if (level == null) return
        val box = RtsWorkBox(checkNotNull(workFirst), checkNotNull(workLast))
        val next = box.resize(face, step, level.minY, level.maxY)
        workFirst = next.first()
        workLast = next.last()
        workError = ""
        fillVertexFields()
        syncWorldState()
    }

    private fun issue(
        action: WideAreaInterference.Action,
        first: BlockPos,
        second: BlockPos,
        entityTarget: UUID?
    ) {
        issue(action, first, second, entityTarget, selectedTargets.toList())
    }

    private fun issue(
        action: WideAreaInterference.Action,
        first: BlockPos,
        second: BlockPos,
        entityTarget: UUID?,
        targets: List<UUID>
    ) {
        issue(action, first, second, entityTarget, targets, "")
    }

    private fun issue(
        action: WideAreaInterference.Action,
        first: BlockPos,
        second: BlockPos,
        entityTarget: UUID?,
        targets: List<UUID>,
        workData: String
    ) {
        val recipients = if (action == WideAreaInterference.Action.QUERY_WORK) targets.take(1) else targets
        for (start in recipients.indices step WideAreaInterference.MAX_TARGETS) {
            val batch = recipients.subList(start, minOf(start + WideAreaInterference.MAX_TARGETS, recipients.size))
            MisakaNetworkClient.send(
                WideAreaInterference.CommandPacket(
                    MentaloutRequestGuard.nextClientSequence(), action, batch, first, second, entityTarget, workData
                )
            )
        }
    }

    private fun isClick(): Boolean = Math.hypot(dragEndX - dragStartX, dragEndY - dragStartY) < Math.max(3, scaled(4f))

    private fun marqueeEntities(): List<LivingEntity> {
        val drag = normalizedDrag()
        val hits = ArrayList<LivingEntity>()
        for (entity in visibleEntities()) {
            val center = project(entity)
            if (center != null && drag.contains(center.x, center.y) &&
                !(workPanelVisible() && workPanel.contains(center.x, center.y))
            ) hits.add(entity)
        }
        return hits
    }

    private fun completeWorldSelection() {
        val click = isClick()
        val hits: List<LivingEntity>
        if (click) {
            val entity = raycastEntity(dragEndX, dragEndY)
            hits = if (entity == null) emptyList() else listOf(entity)
        } else {
            hits = marqueeEntities()
        }
        if (!additiveSelection) {
            selectedTargets.clear()
            pendingSelection.clear()
        }
        val enroll = ArrayList<UUID>()
        for (entity in hits) {
            val id = entity.uuid
            if (subtractSelection || click && additiveSelection &&
                (selectedTargets.contains(id) || pendingSelection.contains(id))
            ) {
                selectedTargets.remove(id)
                pendingSelection.remove(id)
            } else if (MentaloutRosterClientState.isControlledTarget(id)) {
                selectedTargets.add(id)
            } else if (pendingSelection.add(id)) {
                enroll.add(id)
            }
        }
        if (enroll.isNotEmpty()) enrollmentTimeout = 100
        for (start in 0 until enroll.size step WideAreaInterference.MAX_TARGETS) {
            val batch = enroll.subList(start, Math.min(start + WideAreaInterference.MAX_TARGETS, enroll.size))
            MisakaNetworkClient.send(
                WideAreaInterference.EnrollPacket(
                    MentaloutRequestGuard.nextClientSequence(), batch
                )
            )
        }
    }

    private fun raycastEntity(mouseX: Double, mouseY: Double): LivingEntity? {
        if (minecraft.level == null) return null
        var best: LivingEntity? = null
        var bestDistance = Double.MAX_VALUE
        for (entity in visibleEntities()) {
            val center = project(entity)
            if (center == null) continue
            val distance = Math.hypot(mouseX - center.x, mouseY - center.y)
            val bounds = projectBounds(entity.boundingBox.inflate(0.20))
            if (distance > Math.max(3, scaled(4f)) && (bounds == null || !bounds.contains(mouseX, mouseY))) continue
            if (distance < bestDistance) {
                bestDistance = distance
                best = entity
            }
        }
        return best
    }

    private fun raycastBlock(mouseX: Double, mouseY: Double): BlockPos? {
        val hit = raycastBlockHit(mouseX, mouseY)
        return hit?.blockPos?.immutable()
    }

    private fun raycastMoveDestination(mouseX: Double, mouseY: Double): BlockPos? {
        val hit = raycastBlockHit(mouseX, mouseY)
        return hit?.let { it.blockPos.relative(it.direction).immutable() }
    }

    private fun raycastBlockHit(mouseX: Double, mouseY: Double): BlockHitResult? {
        val level = minecraft.level ?: return null
        val player = minecraft.player ?: return null
        val camera = minecraft.gameRenderer.mainCamera()
        val origin = camera.position()
        val direction = rayDirection(mouseX, mouseY)
        val hit = level.clip(object : ClipContext(
            origin,
            origin.add(direction.scale(WideAreaInterferenceClientState.pickDistance())),
            ClipContext.Block.OUTLINE,
            ClipContext.Fluid.NONE,
            player
        ) {
            override fun getBlockShape(state: BlockState, level: BlockGetter, pos: BlockPos): VoxelShape {
                return if (WideAreaInterferenceClientState.isBlockHidden(pos)) Shapes.empty() else super.getBlockShape(
                    state,
                    level,
                    pos
                )
            }
        })
        return if (hit.getType() == HitResult.Type.BLOCK) hit else null
    }

    private fun rayDirection(mouseX: Double, mouseY: Double): Vec3 {
        val renderedDirection =
            WideAreaInterferenceClientState.rayDirection(mouseX, mouseY, width.toDouble(), height.toDouble())
        if (renderedDirection != null) return renderedDirection
        val camera = minecraft.gameRenderer.mainCamera()
        val forward = Vec3.directionFromRotation(camera.xRot(), camera.yRot())
        val right = forward.cross(Vec3(0.0, 1.0, 0.0)).normalize()
        val up = right.cross(forward).normalize()
        val nx = (mouseX - width / 2.0) / (width / 2.0)
        val ny = (mouseY - height / 2.0) / (height / 2.0)
        val tangent = Math.tan(Math.toRadians(minecraft.options.fov().get().toDouble()) / 2.0)
        val aspect = width.toDouble() / height
        return forward.add(right.scale(nx * tangent * aspect)).subtract(up.scale(ny * tangent)).normalize()
    }

    private fun visibleEntities(): List<LivingEntity> {
        val level = minecraft.level ?: return emptyList()
        val player = minecraft.player ?: return emptyList()
        val range = WideAreaInterference.MAX_COMMAND_RANGE
        return level.getEntitiesOfClass(
            LivingEntity::class.java,
            player.boundingBox.inflate(range)
        ) { entity ->
            entity !== player && entity.isAlive && !entity.isRemoved &&
                    player.distanceToSqr(entity) <= range * range
        }
    }

    private fun project(entity: LivingEntity): ScreenPoint? = project(entity.boundingBox.getCenter())

    private fun project(point: Vec3): ScreenPoint? {
        val rendered = WideAreaInterferenceClientState.projectWorld(point, width.toDouble(), height.toDouble())
        if (rendered != null) return ScreenPoint(rendered.x(), rendered.y())
        val camera = minecraft.gameRenderer.mainCamera()
        val forward = Vec3.directionFromRotation(camera.xRot(), camera.yRot())
        val right = forward.cross(Vec3(0.0, 1.0, 0.0)).normalize()
        val up = right.cross(forward).normalize()
        val delta = point.subtract(camera.position())
        val depth = delta.dot(forward)
        if (depth <= 0.1) return null
        val tangent = Math.tan(Math.toRadians(minecraft.options.fov().get().toDouble()) / 2.0)
        val aspect = width.toDouble() / height
        val nx = delta.dot(right) / (depth * tangent * aspect)
        val ny = delta.dot(up) / (depth * tangent)
        return ScreenPoint((nx + 1.0) * width / 2.0, (1.0 - ny) * height / 2.0)
    }

    private fun projectBounds(box: AABB): ProjectedBounds? {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var projected = false
        for (x in doubleArrayOf(box.minX, box.maxX)) {
            for (y in doubleArrayOf(box.minY, box.maxY)) {
                for (z in doubleArrayOf(box.minZ, box.maxZ)) {
                    val point = project(Vec3(x, y, z))
                    if (point == null) continue
                    projected = true
                    minX = Math.min(minX, point.x)
                    minY = Math.min(minY, point.y)
                    maxX = Math.max(maxX, point.x)
                    maxY = Math.max(maxY, point.y)
                }
            }
        }
        return if (projected) ProjectedBounds(minX, minY, maxX, maxY) else null
    }

    private fun beginDrag(mode: DragMode, x: Double, y: Double) {
        dragMode = mode
        val first = regionFirst
        if (first != null && (mode == DragMode.REGION || mode == DragMode.HIDE)) {
            val hit = raycastBlockHit(x, y)
            selectionPlaneY = hit?.location?.y ?: (first.y + 1.0)
        }
        dragStartX = x
        dragEndX = x
        dragStartY = y
        dragEndY = y
    }

    private fun regionDimensions(): IntArray {
        val first = regionFirst
        val last = regionLast
        if (first == null || last == null) return intArrayOf(1, regionHeight, 1)
        return intArrayOf(
            Math.abs(first.x - last.x) + 1,
            regionHeight,
            Math.abs(first.z - last.z) + 1
        )
    }

    private fun clampRegionVerticalOffset() {
        val level = minecraft.level ?: return
        val first = regionFirst ?: return
        val last = regionLast ?: return
        val baseTopY = minOf(first.y, last.y)
        val minimumOffset = level.minY + regionHeight - 1 - baseTopY
        val maximumOffset = level.maxY - 1 - baseTopY
        regionVerticalOffset = regionVerticalOffset.coerceIn(minimumOffset, maximumOffset)
    }

    private fun normalizedDrag(): Rect {
        val x = Math.floor(Math.min(dragStartX, dragEndX)).toInt()
        val y = Math.floor(Math.min(dragStartY, dragEndY)).toInt()
        val right = kotlin.math.ceil(Math.max(dragStartX, dragEndX)).toInt()
        val bottom = kotlin.math.ceil(Math.max(dragStartY, dragEndY)).toInt()
        return Rect(x, y, Math.max(1, right - x), Math.max(1, bottom - y))
    }

    private fun rosterVisibleRows(): Int {
        val listTop = rosterListTop()
        val listBottom = roster.bottom() - rosterFooterHeight
        return Math.max(0, (listBottom - listTop) / Math.max(1, rowHeight))
    }

    private fun maxRosterScroll(entryCount: Int): Int = Math.max(0, entryCount - Math.max(1, rosterVisibleRows()))

    private fun rosterVisualRowAt(
        entries: List<MentaloutRosterClientState.Entry>,
        mouseX: Double,
        mouseY: Double
    ): Int {
        val listTop = rosterListTop()
        val listBottom = roster.bottom() - rosterFooterHeight
        if (mouseY < listTop || mouseY >= listBottom) return -1
        val visible = rosterVisibleRows()
        rosterScroll = Mth.clamp(rosterScroll, 0, maxRosterScroll(entries.size))
        for (visual in 0 until minOf(visible, entries.size - rosterScroll)) {
            if (rowBounds(visual).contains(mouseX, mouseY)) return visual
        }
        return -1
    }

    private fun rowBounds(visualRow: Int): Rect {
        val rowInset = scaled(2.0f)
        return Rect(
            roster.x + rowInset,
            rosterListTop() + visualRow * rowHeight,
            roster.width - rowInset * 2,
            rowHeight - 1
        )
    }

    private fun removeButton(row: Rect): Rect {
        val inset = scaled(2.0f)
        val width = scaled(14.0f)
        return Rect(
            row.right() - inset - width, row.y + inset,
            width, Math.max(1, row.height - inset * 2)
        )
    }

    private fun eyeButton(row: Rect): Rect {
        val inset = scaled(2.0f)
        val width = scaled(15.0f)
        val remove = removeButton(row)
        return Rect(
            remove.x - scaled(2.0f) - width, row.y + inset,
            width, Math.max(1, row.height - inset * 2)
        )
    }

    private fun toggleSelection(id: UUID) {
        if (!selectedTargets.remove(id)) selectedTargets.add(id)
    }

    private fun findEntry(id: UUID): MentaloutRosterClientState.Entry? {
        return MentaloutRosterClientState.snapshot().entries().firstOrNull { it.targetUuid() == id }
    }

    private fun shiftDown(): Boolean {
        return InputConstants.isKeyDown(InputConstants.KEY_LSHIFT) ||
                InputConstants.isKeyDown(InputConstants.KEY_RSHIFT)
    }

    private fun controlDown(): Boolean {
        return InputConstants.isKeyDown(InputConstants.KEY_LCONTROL) ||
                InputConstants.isKeyDown(InputConstants.KEY_RCONTROL)
    }

    private fun altDown(): Boolean {
        return InputConstants.isKeyDown(InputConstants.KEY_LALT) ||
                InputConstants.isKeyDown(InputConstants.KEY_RALT)
    }

    private fun button(
        graphics: ProgramUiGraphics,
        bounds: Rect,
        label: Component,
        mouseX: Int,
        mouseY: Int,
        enabled: Boolean,
        selected: Boolean
    ) {
        val hover = enabled && bounds.contains(mouseX, mouseY)
        SkillChromeDraw.drawPlaneControl(
            graphics, bounds.x, bounds.y, bounds.width, bounds.height,
            enabled, selected, hover, false, SELECTION
        )
        val labelText = label.string
        if (bounds.contains(mouseX, mouseY) && roster.contains(mouseX, mouseY)) hoverText = labelText
        val labelWidth = Math.max(1, bounds.width - (if (bounds.x < roster.right()) 2 else scaled(6.0f)))
        val fontSize = fitFontSize(labelText, bodyFontSize, labelWidth.toFloat())
        centeredText(
            graphics,
            labelText,
            bounds.x + bounds.width / 2.0f,
            bounds.y + centeredTextY(bounds.height, fontSize),
            if (enabled) (if (selected || hover) PRIMARY else SECONDARY) else DISABLED,
            fontSize,
            labelWidth
        )
    }

    private fun iconButton(
        graphics: ProgramUiGraphics,
        bounds: Rect,
        glyph: String,
        mouseX: Int,
        mouseY: Int,
        selected: Boolean
    ) {
        val hover = bounds.contains(mouseX, mouseY)
        SkillChromeDraw.drawPlaneControl(
            graphics, bounds.x, bounds.y, bounds.width, bounds.height,
            true, selected, hover, false, SELECTION
        )
        val fontSize = (bounds.height * 0.62f).coerceIn(SkillGuiTokens.FONT_MIN_READABLE, bodyFontSize)
        centeredText(
            graphics,
            glyph,
            bounds.x + bounds.width / 2.0f,
            bounds.y + centeredTextY(bounds.height, fontSize),
            if (selected || hover) PRIMARY else SECONDARY,
            fontSize,
            bounds.width - 2
        )
    }

    private fun text(
        graphics: ProgramUiGraphics,
        value: String,
        x: Int,
        y: Int,
        color: Int,
        fontSize: Float,
        maximumWidth: Int
    ) {
        graphics.text(value, x.toFloat(), y.toFloat(), color, fontSize, maximumWidth.toFloat())
    }

    private fun centeredText(
        graphics: ProgramUiGraphics,
        value: String,
        centerX: Float,
        y: Int,
        color: Int,
        fontSize: Float,
        maximumWidth: Int
    ) {
        graphics.centeredText(value, centerX, y.toFloat(), color, fontSize, maximumWidth.toFloat())
    }

    private fun wrappedText(
        graphics: ProgramUiGraphics,
        value: String,
        x: Int,
        y: Int,
        fontSize: Float,
        maximumWidth: Int,
        lineHeight: Int
    ) {
        val lines = ProgramUiGraphics.wrap(value, maximumWidth.toFloat(), fontSize)
        val count = Math.min(3, lines.size)
        for (index in 0 until count) {
            var line = lines[index]
            if (index == count - 1 && lines.size > count) {
                line = ProgramUiGraphics.fit(line + "…", maximumWidth.toFloat(), fontSize)
            }
            text(graphics, line, x, y + index * lineHeight, SECONDARY, fontSize, maximumWidth)
        }
    }

    private fun fitFontSize(value: String?, preferred: Float, maximumWidth: Float): Float {
        if (value == null || value.isEmpty() || maximumWidth <= 0.0f) return preferred
        val width = TextWidget.getTextWidth(value, preferred)
        if (width <= maximumWidth) return preferred
        return Math.max(SkillGuiTokens.FONT_MIN_READABLE, preferred * maximumWidth / width)
    }

    private fun centeredTextY(height: Int, fontSize: Float): Int {
        val textHeight = TextWidget.getTextHeight("Ag", fontSize)
        return Math.max(0, Math.round((height - textHeight) / 2.0f))
    }

    override fun removed() {
        SkillSoundClient.playLocal(AddonSkillSounds.WIDE_AREA_INTERFERENCE_CLOSE)
        WorkOrderClientState.clear()
        WideAreaInterferenceClientState.close()
        super.removed()
    }

    override fun isPauseScreen(): Boolean = false

    private enum class DragMode {
        NONE,
        SELECT,
        RESIZE,
        REGION,
        HIDE,
        PAN
    }

    private data class Rect(val x: Int, val y: Int, val width: Int, val height: Int) {
        fun right(): Int = x + width

        fun bottom(): Int = y + height

        fun contains(pointX: Int, pointY: Int) = contains(pointX.toDouble(), pointY.toDouble())

        fun contains(pointX: Double, pointY: Double): Boolean =
            pointX >= x && pointX < right() && pointY >= y && pointY < bottom()
    }

    private data class ScreenPoint(val x: Double, val y: Double)

    private data class TargetTile(val targetId: UUID, val bounds: Rect)

    private data class ProjectedBounds(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
        fun contains(x: Double, y: Double): Boolean = x >= minX && x <= maxX && y >= minY && y <= maxY
    }

    companion object {
        private val PANEL = SkillGuiTokens.SURFACE_PANEL
        private val PANEL_SOFT = SkillGuiTokens.SURFACE_PANEL_SOFT
        private val ROW = SkillGuiTokens.SURFACE_ROW
        private val ROW_HOVER = SkillGuiTokens.CONTROL_HOVER
        private val ROW_SELECTED = SkillGuiTokens.CONTROL_SELECTED
        private val PRIMARY = SkillGuiTokens.TEXT_PRIMARY
        private val SECONDARY = SkillGuiTokens.TEXT_SECONDARY
        private val DISABLED = SkillGuiTokens.TEXT_DISABLED
        private val SELECTION = AddonResources.ACCENT_MENTALOUT
        private const val CONTROLLED = 0xFFFF7A18.toInt()
        private const val DESIGN_WIDTH = 960.0f
        private const val DESIGN_HEIGHT = 540.0f
        private val EMPTY_RECT = Rect(0, 0, 0, 0)
        private val OPERATION_LABELS = arrayOf(
            "screen.academy.wide_area_interference.move",
            "screen.academy.wide_area_interference.misidentification",
            "screen.academy.wide_area_interference.stupor",
            "screen.academy.wide_area_interference.impression",
            "screen.academy.wide_area_interference.work",
            "screen.academy.wide_area_interference.coordinated_empower",
            "screen.academy.wide_area_interference.wide_area_empower"
        )

        private fun check(value: Boolean): String = if (value) "[x] " else "[ ] "

        private fun positionText(pos: BlockPos?): String =
            if (pos == null) " —" else " " + pos.x + ", " + pos.y + ", " + pos.z

        private fun isPanButton(event: MouseButtonEvent): Boolean {
            return event.button() == InputConstants.MOUSE_BUTTON_RIGHT || event.button() == InputConstants.MOUSE_BUTTON_MIDDLE
        }

        private fun operationActions(): Array<WideAreaInterference.Action> {
            return arrayOf(
                WideAreaInterference.Action.MOVE,
                WideAreaInterference.Action.MISIDENTIFICATION,
                WideAreaInterference.Action.STUPOR,
                WideAreaInterference.Action.IMPRESSION,
                WideAreaInterference.Action.WORK,
                WideAreaInterference.Action.COORDINATED_EMPOWER,
                WideAreaInterference.Action.WIDE_AREA_EMPOWER
            )
        }

        private fun border(graphics: ProgramUiGraphics, rect: Rect, color: Int) {
            SkillChromeDraw.strokeRectExact(graphics, rect.x, rect.y, rect.width, rect.height, color)
        }
    }
}
