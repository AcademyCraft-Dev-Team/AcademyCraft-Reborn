package org.academy.internal.client.gui.screen

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.chrome.SkillChromeDraw
import org.academy.api.client.gui.chrome.SkillGuiTokens
import org.academy.api.client.gui.chrome.SkillTypography
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.util.ClientUtil
import org.academy.internal.client.gui.AcademyGuiFont
import org.academy.internal.client.gui.OperationGuideOverlay
import org.academy.internal.client.gui.layout.*
import org.academy.internal.common.ability.teleport.skills.lv3.LocationTeleport
import org.academy.internal.common.skilldata.LocationTeleportData.Mark
import org.misaka.MisakaNetworkClient

class LocationTeleportScreen : UiScreen(label("title")) {
    private val uiFont = AcademyGuiFont.get()
    private val book = LocationTeleportBook()
    private val guide = OperationGuideOverlay()
    private lateinit var layout: LocationTeleportLayout
    private lateinit var nameBox: EditBox
    private var coordinateBoxes = emptyList<EditBox>()
    private var page = LocationTeleportPage.LIST
    private var returnPage = LocationTeleportPage.LIST
    private var useCurrent = true
    private var invalidAxes = emptySet<Int>()
    private var scroll = 0
    private var lastClickedIndex = -1
    private var lastClickedMark: Mark? = null
    private var lastClickNanos = 0L
    private var teleportOnRelease = false

    private fun clearDoubleClick() {
        lastClickedIndex = -1
        lastClickedMark = null
        lastClickNanos = 0L
        teleportOnRelease = false
    }

    override fun onInit() {
        val firstInit = !::nameBox.isInitialized
        val name = if (firstInit) "" else nameBox.value
        val coordinates = coordinateBoxes.map { it.value }
        nameBox = input(label("name"), 64, name).also { it.setHint(label("name")) }
        coordinateBoxes = AXES.mapIndexed { axis, name ->
            input(Component.literal(name), Int.MAX_VALUE, coordinates.getOrElse(axis) { "" }).also { box ->
                box.setResponder { if (invalidAxes.isNotEmpty()) validateCoordinates() }
            }
        }
        repositionElements()
        if (firstInit) requestMarks()
    }

    override fun repositionElements() {
        if (!::nameBox.isInitialized) return
        book.cancelRemoval()
        clearDoubleClick()
        updateLayout()
    }

    override fun removed() {
        guide.reset()
        super.removed()
    }

    private fun input(name: Component, maxLength: Int, value: String): EditBox =
        addWidget(EditBox(uiFont, 0, 0, 1, 10, name).also {
            it.isBordered = false
            it.setTextColor(TEXT)
            it.textShadow = false
            it.setMaxLength(maxLength)
            it.value = value
        })

    private fun updateLayout() {
        book.endDrag()
        val guideLabel =
            if (width < 350) Component.literal("?") else Component.translatable("screen.academy.operation_guide")
        val header = LocationTeleportHeaderWidths(
            uiFont.width(label("refresh")) + 8,
            uiFont.width(label("close")) + 8, uiFont.width(guideLabel) + 20
        )
        layout = buildLocationTeleportLayout(width, height, page, header)
        guide.reset()
        val form = layout.form
        placeInput(nameBox, form?.name, 5)
        coordinateBoxes.forEachIndexed { index, box ->
            placeInput(box, if (useCurrent) null else form?.coordinates?.get(index), 16)
        }
        clampScroll()
    }

    private fun placeInput(box: EditBox, frame: LocationTeleportRect?, padding: Int) {
        if (frame == null && focused === box) clearInputFocus()
        box.visible = frame != null
        box.active = box.visible
        if (frame != null) {
            box.x = frame.x + padding
            box.y = SkillTypography.centerY(frame.y, frame.height, uiFont)
            box.width = frame.width - padding - 4
        }
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        if (!::layout.isInitialized) return
        val panel = layout.panel
        if (layout.title.width <= 0 || panel.height < 48) return
        SkillChromeDraw.drawTerminalFrame(graphics, panel.x, panel.y, panel.width, panel.height)
        SkillChromeDraw.drawTitleAccentTick(graphics, panel.x + 6, panel.y + 6, 10, ACCENT)
        val titleBounds = layout.title.copy(x = layout.title.x + 5, width = (layout.title.width - 5).coerceAtLeast(0))
        text(graphics, titleBounds, title, TEXT, mouseX, mouseY)
        fill(graphics, layout.headerRule, HEADER_RULE)
        fill(graphics, layout.footerRule, DIVIDER)
        layout.splitRule?.let { fill(graphics, it, DIVIDER) }

        if (layout.restricted) {
            guide.reset()
            if (panel.height >= 66) {
                text(graphics, layout.title.copy(y = panel.y + 29), label("small_window"), MUTED, mouseX, mouseY)
            }
            action(graphics, layout.footerPrimary, label("close"), mouseX, mouseY, primary = true)
            return
        }

        layout.refresh?.let { action(graphics, it, label("refresh"), mouseX, mouseY, quiet = true) }
        layout.close?.let { action(graphics, it, label("close"), mouseX, mouseY, quiet = true) }
        layout.tabs.getOrNull(0)?.let {
            action(graphics, it, label("marks"), mouseX, mouseY, selected = page == LocationTeleportPage.LIST)
            action(
                graphics,
                layout.tabs[1],
                label("details"),
                mouseX,
                mouseY,
                selected = page == LocationTeleportPage.DETAIL
            )
        }
        layout.marks?.let { renderMarks(graphics, it, mouseX, mouseY) }
        layout.detail?.let { renderDetail(graphics, it, mouseX, mouseY) }
        layout.form?.let { renderForm(graphics, it, mouseX, mouseY, a) }
        renderFooter(graphics, mouseX, mouseY)
        if (book.confirmingIndex != null) guide.reset()
        else guide.render(graphics, uiFont, mouseX, mouseY, panel.right, layout.title.y, label("guide"))
    }

    private fun renderMarks(
        graphics: GuiGraphicsExtractor,
        list: LocationTeleportListLayout,
        mouseX: Int,
        mouseY: Int
    ) {
        text(graphics, list.heading, label("marks"), MUTED, mouseX, mouseY)
        val hint = when {
            book.awaitingRemoval -> label("waiting_update")
            !book.hasSnapshot -> label("loading")
            book.marks.isEmpty() -> Component.translatable("academy.location_teleport.empty")
            book.multiSelected -> label("selected_count", book.selectedRange.count())
            else -> label("selection_hint")
        }

        val rows = list.rows
        val visible = minOf(list.visibleRows, book.marks.size - scroll)
        val inViewport = rows.contains(mouseX.toDouble(), mouseY.toDouble())
        graphics.enableScissor(rows.x, rows.y, rows.right, rows.bottom)
        for (slot in 0 until visible) {
            val index = scroll + slot
            val mark = book.marks.getOrNull(index) ?: break
            val row = list.row(slot)
            val selected = index in book.selectedRange
            val hovered = book.canUseIndices && inViewport && contains(row, mouseX, mouseY)
            fill(
                graphics, row, when {
                    selected -> SELECTED
                    hovered -> HOVER
                    else -> ROW
                }
            )
            if (selected) graphics.fill(row.x, row.y, row.x + 2, row.bottom, ACCENT)
            val name = displayName(mark, index)
            val flags = when {
                index == book.quickIndex && index == book.defensiveIndex -> label("row_both")
                index == book.quickIndex -> label("row_quick")
                index == book.defensiveIndex -> label("row_defensive")
                else -> null
            }
            val tpPill = if (book.canUseIndices && !book.multiSelected && (hovered || selected))
                visibleRowTeleportButton(list, slot) else null
            val rightLimit = tpPill?.x?.minus(4) ?: (row.right - 5)
            val content = LocationTeleportRect(
                row.x + 6,
                baseline(row),
                (rightLimit - (row.x + 6)).coerceAtLeast(0),
                uiFont.lineHeight
            )
            val flagsWidth = flags?.let { uiFont.width(it) + 6 } ?: 0
            val nameFrame = content.copy(width = (content.width - flagsWidth).coerceAtLeast(0))
            text(graphics, nameFrame, name, if (book.canUseIndices) TEXT else MUTED, mouseX, mouseY)
            if (flags != null && content.width > flagsWidth) {
                val flagX = nameFrame.x + uiFont.width(clipped(name.string, nameFrame.width)) + 6
                text(
                    graphics,
                    content.copy(x = flagX, width = (content.right - flagX).coerceAtLeast(0)),
                    flags,
                    ACCENT,
                    mouseX,
                    mouseY
                )
            }
            if (tpPill != null) {
                val pillHover = inViewport && contains(tpPill, mouseX, mouseY)
                SkillChromeDraw.drawPlaneControl(
                    graphics, tpPill.x, tpPill.y, tpPill.width, tpPill.height,
                    enabled = true, selected = false, hovered = pillHover, primary = true
                )
                SkillTypography.drawLabel(
                    graphics, uiFont, label("teleport"),
                    tpPill.x + 2, tpPill.y, tpPill.width - 4, tpPill.height,
                    if (pillHover) TEXT else MUTED, mouseX, mouseY, centered = true
                )
            }
        }
        graphics.disableScissor()
        text(graphics, list.hint(visible), hint, MUTED, mouseX, mouseY)

        val maxScroll = maxScroll(list)
        if (maxScroll > 0) {
            val track = list.track
            val fraction = list.visibleRows.toFloat() / book.marks.size.coerceAtLeast(1)
            SkillChromeDraw.drawScrollBar(
                graphics,
                track.x,
                track.y,
                track.width,
                track.height,
                scroll,
                maxScroll,
                fraction
            )
        }
    }

    private fun renderDetail(
        graphics: GuiGraphicsExtractor,
        detail: LocationTeleportDetailLayout,
        mouseX: Int,
        mouseY: Int
    ) {
        val index = book.selectedIndex
        val mark = index?.let { book.marks[it] }
        if (index == null || mark == null) {
            val status =
                if (book.awaitingRemoval) "waiting_update" else if (!book.hasSnapshot) "loading" else "select_mark"
            text(graphics, detail.name, label(status), MUTED, mouseX, mouseY)
            return
        }
        if (book.multiSelected) {
            val last = book.selectedRange.last
            text(graphics, detail.name, label("selected_count", book.selectedRange.count()), TEXT, mouseX, mouseY)
            detailRow(graphics, detail.dimension, displayName(mark, index), mouseX, mouseY)
            detailRow(graphics, detail.coordinates, displayName(book.marks[last], last), mouseX, mouseY)
            return
        }
        text(graphics, detail.name, displayName(mark, index), TEXT, mouseX, mouseY)
        val dimension = when (mark.dimension()) {
            "minecraft:overworld" -> label("overworld")
            "minecraft:the_nether" -> label("nether")
            "minecraft:the_end" -> label("end")
            else -> Component.literal(mark.dimension())
        }
        detailRow(graphics, detail.dimension, label("dimension", dimension), mouseX, mouseY)
        val xyz = Component.literal("X ${mark.x()}  Y ${mark.y()}  Z ${mark.z()}")
        detailRow(graphics, detail.coordinates, xyz, mouseX, mouseY)
        fill(graphics, detail.separator, DIVIDER)
        toggleDetailRow(graphics, detail.quick, label("quick"), index == book.quickIndex, mouseX, mouseY)
        toggleDetailRow(graphics, detail.defensive, label("defensive"), index == book.defensiveIndex, mouseX, mouseY)
        if (book.confirmingIndex == index) {
            action(graphics, detail.removalActions[0], label("confirm_remove"), mouseX, mouseY, primary = true)
            action(
                graphics,
                detail.removalActions[1],
                Component.translatable("gui.cancel"),
                mouseX,
                mouseY,
                quiet = true
            )
        } else {
            action(graphics, detail.remove, label("remove"), mouseX, mouseY, quiet = true, leftAligned = true)
        }
    }

    private fun toggleDetailRow(
        graphics: GuiGraphicsExtractor, bounds: LocationTeleportRect, title: Component,
        checked: Boolean, mouseX: Int, mouseY: Int
    ) {
        val hovered = contains(bounds, mouseX, mouseY)
        fill(graphics, bounds, if (hovered) HOVER else ROW)
        if (checked) graphics.fill(bounds.x, bounds.y, bounds.x + 2, bounds.bottom, ACCENT)
        val toggleW = 20
        val toggleH = 10
        val toggleX = bounds.right - toggleW - 4
        val toggleY = bounds.y + (bounds.height - toggleH) / 2
        val labelBounds = LocationTeleportRect(
            bounds.x + 5,
            baseline(bounds),
            (toggleX - bounds.x - 8).coerceAtLeast(0),
            uiFont.lineHeight
        )
        text(graphics, labelBounds, title, if (checked || hovered) TEXT else MUTED, mouseX, mouseY)
        SkillChromeDraw.drawToggleSwitch(graphics, toggleX, toggleY, toggleW, toggleH, checked, hovered)
    }

    private fun detailRow(
        graphics: GuiGraphicsExtractor, bounds: LocationTeleportRect, value: Component,
        mouseX: Int, mouseY: Int, interactive: Boolean = false
    ) {
        fill(graphics, bounds, if (interactive && contains(bounds, mouseX, mouseY)) HOVER else ROW)
        text(graphics, rowText(bounds), value, TEXT, mouseX, mouseY)
    }

    private fun baseline(bounds: LocationTeleportRect): Int = SkillTypography.centerY(bounds.y, bounds.height, uiFont)

    private fun rowText(bounds: LocationTeleportRect): LocationTeleportRect =
        bounds.inset(5, 0).copy(y = baseline(bounds), height = uiFont.lineHeight)

    private fun visibleRowTeleportButton(list: LocationTeleportListLayout, slot: Int): LocationTeleportRect? {
        val row = list.row(slot)
        if (row.width < 110 || row.height < 12) return null
        val btnW = minOf(44, maxOf(28, uiFont.width(label("teleport")) + 8))
        val btnH = (row.height - 4).coerceIn(8, row.height - 2)
        val btnY = row.y + (row.height - btnH) / 2
        val raw = LocationTeleportRect(row.right - btnW - 2, btnY, btnW, btnH)
        return clipToViewport(raw, list.rows)
    }

    private fun clipToViewport(rect: LocationTeleportRect, viewport: LocationTeleportRect): LocationTeleportRect? {
        val left = maxOf(rect.x, viewport.x)
        val top = maxOf(rect.y, viewport.y)
        val right = minOf(rect.right, viewport.right)
        val bottom = minOf(rect.bottom, viewport.bottom)
        if (right - left < 8 || bottom - top < 8) return null
        return LocationTeleportRect(left, top, right - left, bottom - top)
    }

    private fun renderForm(
        graphics: GuiGraphicsExtractor,
        form: LocationTeleportFormLayout,
        mouseX: Int,
        mouseY: Int,
        a: Float
    ) {
        text(graphics, form.heading, label("form_title"), TEXT, mouseX, mouseY)
        action(graphics, form.mode[0], label("current_position"), mouseX, mouseY, selected = useCurrent)
        action(graphics, form.mode[1], label("manual_coordinates"), mouseX, mouseY, selected = !useCurrent)
        renderInput(graphics, form.name, nameBox, mouseX, mouseY, a)
        if (!useCurrent) {
            form.coordinates.forEachIndexed { axis, frame ->
                renderInput(graphics, frame, coordinateBoxes[axis], mouseX, mouseY, a, AXES[axis], axis in invalidAxes)
            }
            if (invalidAxes.isNotEmpty()) text(
                graphics,
                form.error,
                label("invalid_coordinates"),
                ERROR,
                mouseX,
                mouseY
            )
        }
    }

    private fun renderInput(
        graphics: GuiGraphicsExtractor, bounds: LocationTeleportRect, box: EditBox,
        mouseX: Int, mouseY: Int, a: Float, axis: String? = null, invalid: Boolean = false
    ) {
        SkillChromeDraw.drawUnderlineInput(
            graphics,
            bounds.x,
            bounds.y,
            bounds.width,
            bounds.height,
            box.isFocused,
            invalid,
            ACCENT
        )
        if (axis != null) graphics.text(uiFont, axis, bounds.x + 5, box.y, if (invalid) ERROR else MUTED, false)
        val content = bounds.inset(2, 1)
        graphics.enableScissor(content.x, content.y, content.right, content.bottom)
        box.extractRenderState(graphics, mouseX, mouseY, a)
        graphics.disableScissor()
    }

    private fun renderFooter(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (book.multiSelected && layout.form == null) {
            layout.footerSecondary?.let {
                action(
                    graphics,
                    it,
                    Component.translatable("gui.cancel"),
                    mouseX,
                    mouseY,
                    quiet = true,
                    leftAligned = true
                )
            }
            val deletion = if (book.confirmingIndex != null) label("confirm_remove")
            else label("remove_count", book.selectedRange.count())
            action(graphics, layout.footerPrimary, deletion, mouseX, mouseY, primary = true)
            return
        }
        val adding = layout.form != null
        val secondary = if (adding) Component.translatable("gui.cancel") else label("add")
        layout.footerSecondary?.let {
            action(
                graphics, it, secondary, mouseX, mouseY, enabled = adding || !book.awaitingRemoval,
                quiet = true, leftAligned = true
            )
        }
        action(
            graphics, layout.footerPrimary, label(if (adding) "save" else "teleport"), mouseX, mouseY,
            enabled = adding || book.selectedIndex != null, primary = true
        )
    }

    private fun action(
        graphics: GuiGraphicsExtractor, bounds: LocationTeleportRect, label: Component, mouseX: Int, mouseY: Int,
        enabled: Boolean = true, selected: Boolean = false, primary: Boolean = false,
        quiet: Boolean = false, leftAligned: Boolean = false
    ) {
        val hovered = enabled && contains(bounds, mouseX, mouseY)
        if (!quiet) controlSurface(graphics, bounds, enabled, selected, hovered, primary)
        else if (hovered) fill(graphics, bounds, HOVER)
        val text = clipped(label.string, bounds.width - 8)
        val color = when {
            !enabled -> DISABLED
            selected || hovered || primary -> TEXT
            else -> MUTED
        }
        val x = if (leftAligned) bounds.x else bounds.x + (bounds.width - uiFont.width(text)) / 2
        graphics.text(uiFont, text, x, baseline(bounds), color, false)
        if (hovered && text != label.string) graphics.setTooltipForNextFrame(uiFont, label, mouseX, mouseY)
    }

    private fun controlSurface(
        graphics: GuiGraphicsExtractor, bounds: LocationTeleportRect, enabled: Boolean,
        selected: Boolean, hovered: Boolean, primary: Boolean = false
    ) {
        SkillChromeDraw.drawPlaneControl(
            graphics, bounds.x, bounds.y, bounds.width, bounds.height,
            enabled = enabled, selected = selected, hovered = hovered, primary = primary, accentColor = ACCENT
        )
    }

    private fun text(
        graphics: GuiGraphicsExtractor, frame: LocationTeleportRect, label: Component,
        color: Int, mouseX: Int, mouseY: Int
    ) {
        val text = clipped(label.string, frame.width)
        graphics.text(uiFont, text, frame.x, frame.y, color, false)
        if (text != label.string && contains(frame, mouseX, mouseY)) {
            graphics.setTooltipForNextFrame(uiFont, label, mouseX, mouseY)
        }
    }

    private fun clipped(text: String, width: Int): String {
        if (uiFont.width(text) <= width) return text
        val available = width - uiFont.width("…")
        return if (available < 0) "" else uiFont.plainSubstrByWidth(text, available) + "…"
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT || !::layout.isInitialized) return super.mouseClicked(
            e,
            isDoubleClick
        )
        book.endDrag()
        if (layout.restricted) {
            if (layout.panel.height >= 48 && hit(layout.footerPrimary, e)) {
                ClientUtil.playDownSound()
                onClose()
                return true
            }
            return super.mouseClicked(e, isDoubleClick)
        }
        if (layout.close?.let { hit(it, e) } == true) {
            ClientUtil.playDownSound()
            onClose()
            return true
        }
        val secondary = layout.footerSecondary?.let { hit(it, e) } == true
        val primary = hit(layout.footerPrimary, e)
        val form = layout.form
        if (form != null) {
            if (clickInput(form.name, nameBox, e, isDoubleClick)) return true
            if (!useCurrent) {
                form.coordinates.forEachIndexed { axis, frame ->
                    if (clickInput(frame, coordinateBoxes[axis], e, isDoubleClick)) return true
                }
            }
            clearInputFocus()
            when {
                hit(form.mode[0], e) -> {
                    ClientUtil.playDownSound()
                    setSaveMode(true)
                }

                hit(form.mode[1], e) -> {
                    ClientUtil.playDownSound()
                    setSaveMode(false)
                }

                secondary -> {
                    ClientUtil.playDownSound()
                    changePage(returnPage)
                }

                primary -> {
                    ClientUtil.playDownSound()
                    saveMark()
                }

                else -> return super.mouseClicked(e, isDoubleClick)
            }
            return true
        }

        val marksList = layout.marks
        val slot =
            if (marksList != null && marksList.rows.contains(e.x(), e.y())) marksList.rowAt(e.x(), e.y()) else null
        val index = slot?.let { scroll + it }
        if (marksList != null && slot != null && index != null && index in book.marks.indices && book.canUseIndices) {
            val mark = book.marks[index]
            val tpPill = visibleRowTeleportButton(marksList, slot)
            if (!book.multiSelected && tpPill != null && hit(tpPill, e)) {
                ClientUtil.playDownSound()
                clearDoubleClick()
                MisakaNetworkClient.send(LocationTeleport.TeleportToMarkPacket(index))
                onClose()
                return true
            }
            val now = System.nanoTime()
            teleportOnRelease = !book.multiSelected && lastClickedIndex == index
                    && lastClickedMark == mark
                    && (isDoubleClick || (lastClickNanos != 0L && now - lastClickNanos <= DOUBLE_CLICK_WINDOW_NANOS))
            lastClickedIndex = index
            lastClickedMark = mark
            lastClickNanos = now
            ClientUtil.playDownSound()
            book.select(index)
            return true
        }
        clearDoubleClick()
        val detail = layout.detail
        val selectedIndex = book.selectedIndex
        if (book.multiSelected && selectedIndex != null && (primary || secondary)) {
            ClientUtil.playDownSound()
            when {
                secondary -> book.clearSelection()
                book.confirmingIndex == null -> book.beginRemoval(selectedIndex)
                else -> removeSelection()
            }
            guide.reset()
            return true
        }
        if (!book.multiSelected && detail != null && selectedIndex != null && hit(detail.remove, e)) {
            ClientUtil.playDownSound()
            if (book.confirmingIndex == null) {
                book.beginRemoval(selectedIndex)
            } else if (hit(detail.removalActions[0], e)) {
                removeSelection()
            } else {
                book.cancelRemoval()
            }
            guide.reset()
            return true
        }
        book.cancelRemoval()
        when {
            layout.tabs.getOrNull(0)?.let { hit(it, e) } == true -> {
                ClientUtil.playDownSound()
                changePage(LocationTeleportPage.LIST)
            }

            layout.tabs.getOrNull(1)?.let { hit(it, e) } == true -> {
                ClientUtil.playDownSound()
                changePage(LocationTeleportPage.DETAIL)
            }

            secondary -> if (!book.awaitingRemoval) {
                ClientUtil.playDownSound()
                returnPage = page
                changePage(LocationTeleportPage.ADD)
            }

            layout.refresh?.let { hit(it, e) } == true -> {
                ClientUtil.playDownSound()
                requestMarks()
            }

            primary -> selectedIndex?.let {
                ClientUtil.playDownSound()
                MisakaNetworkClient.send(LocationTeleport.TeleportToMarkPacket(it))
                onClose()
            }

            !book.multiSelected && selectedIndex != null && detail != null && hit(detail.quick, e) -> {
                ClientUtil.playDownSound()
                selectFlag(false)
            }

            !book.multiSelected && selectedIndex != null && detail != null && hit(detail.defensive, e) -> {
                ClientUtil.playDownSound()
                selectFlag(true)
            }

            else -> return super.mouseClicked(e, isDoubleClick)
        }
        return true
    }

    private fun removeSelection() {
        val last = book.selectedRange.last
        val first = book.confirmRemoval() ?: return
        MisakaNetworkClient.send(LocationTeleport.RemoveMarkPacket(first, last, book.revision))
    }

    private fun extendSelection(list: LocationTeleportListLayout, x: Double, y: Double) {
        val slot = list.rowAt(x, y) ?: return
        if (book.extendDrag(scroll + slot)) clearDoubleClick()
    }

    override fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean {
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT || !book.dragging) return super.mouseDragged(
            e,
            mouseX,
            mouseY
        )
        if (!ImGuiUtilApi.wantCaptureMouse()) layout.marks?.let { extendSelection(it, e.x(), e.y()) }
        return true
    }

    override fun mouseReleased(e: MouseButtonEvent): Boolean {
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT || !book.dragging) return super.mouseReleased(e)
        book.endDrag()
        if (teleportOnRelease) {
            val slot = layout.marks?.rowAt(e.x(), e.y())
            if (!ImGuiUtilApi.wantCaptureMouse() && slot != null && scroll + slot == lastClickedIndex) {
                MisakaNetworkClient.send(LocationTeleport.TeleportToMarkPacket(lastClickedIndex))
                onClose()
            }
            clearDoubleClick()
        }
        return true
    }

    private fun clickInput(
        frame: LocationTeleportRect,
        box: EditBox,
        e: MouseButtonEvent,
        doubleClick: Boolean
    ): Boolean {
        if (!hit(frame, e)) return false
        if (!super.mouseClicked(e, doubleClick)) {
            focused = box
        }
        return true
    }

    private fun clearInputFocus() {
        clearFocus()
        isDragging = false
    }

    override fun keyPressed(e: KeyEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureKeyboard()) return true
        if (e.key() == InputConstants.KEY_ESCAPE && ::layout.isInitialized && !layout.restricted) {
            if (page == LocationTeleportPage.ADD) {
                changePage(returnPage)
                return true
            }
            if (book.confirmingIndex != null) {
                book.cancelRemoval()
                return true
            }
            if (book.multiSelected) {
                book.clearSelection()
                return true
            }
        }
        return super.keyPressed(e)
    }

    private fun changePage(page: LocationTeleportPage) {
        if (this.page == page) return
        this.page = page
        book.cancelRemoval()
        clearDoubleClick()
        updateLayout()
    }

    private fun setSaveMode(current: Boolean) {
        if (useCurrent == current) return
        useCurrent = current
        invalidAxes = emptySet()
        updateLayout()
    }

    private fun validateCoordinates(): List<Int?> {
        val values = parseLocationTeleportCoordinates(coordinateBoxes.map { it.value })
        invalidAxes = values.indices.filterTo(mutableSetOf()) { values[it] == null }
        return values
    }

    private fun saveMark() {
        val coordinates = if (useCurrent) listOf(0, 0, 0) else validateCoordinates()
        val (x, y, z) = coordinates
        if (x == null || y == null || z == null) {
            focused = coordinateBoxes[invalidAxes.first()]
            return
        }
        MisakaNetworkClient.send(LocationTeleport.SaveMarkPacket(useCurrent, nameBox.value, x, y, z))
        changePage(LocationTeleportPage.LIST)
    }

    private fun selectFlag(defensive: Boolean) {
        val target = book.flagTarget(defensive) ?: return
        MisakaNetworkClient.send(LocationTeleport.SelectMarkPacket(target, defensive))
    }

    private fun requestMarks() {
        book.cancelRemoval()
        MisakaNetworkClient.send(LocationTeleport.RequestMarksPacket.INSTANCE)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true
        val list = if (::layout.isInitialized) layout.marks else null
        if (list != null && list.panel.contains(mouseX, mouseY) && scrollY != 0.0 && maxScroll(list) > 0) {
            val old = scroll
            scroll = (scroll + if (scrollY > 0) -1 else 1).coerceIn(0, maxScroll(list))
            if (scroll != old) {
                book.cancelRemoval()
                clearDoubleClick()
                extendSelection(list, mouseX, mouseY)
            }
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    private fun maxScroll(list: LocationTeleportListLayout): Int = (book.marks.size - list.visibleRows).coerceAtLeast(0)

    private fun clampScroll() {
        layout.marks?.let { scroll = scroll.coerceIn(0, maxScroll(it)) }
    }

    fun setMarks(marks: List<Mark>, quickMarkIndex: Int, defensiveMarkIndex: Int, revision: Long) {
        clearDoubleClick()
        book.setMarks(marks, quickMarkIndex, defensiveMarkIndex, revision)
        if (::layout.isInitialized) clampScroll()
    }

    private companion object {
        private const val DOUBLE_CLICK_WINDOW_NANOS = 300_000_000L
        private val AXES = listOf("X", "Y", "Z")
        private const val ROW = SkillGuiTokens.SURFACE_ROW
        private const val HOVER = SkillGuiTokens.CONTROL_HOVER
        private const val SELECTED = SkillGuiTokens.CONTROL_SELECTED
        private const val HEADER_RULE = SkillGuiTokens.DIVIDER_STRONG
        private const val DIVIDER = SkillGuiTokens.DIVIDER_INNER
        private const val ACCENT = SkillGuiTokens.ACCENT_TELEPORT
        private const val TEXT = SkillGuiTokens.TEXT_PRIMARY
        private const val MUTED = SkillGuiTokens.TEXT_SECONDARY
        private const val DISABLED = SkillGuiTokens.TEXT_DISABLED
        private const val ERROR = SkillGuiTokens.SEMANTIC_DANGER

        private fun label(key: String, vararg args: Any): Component =
            Component.translatable("screen.academy.location_teleport.$key", *args)

        private fun displayName(mark: Mark, index: Int): Component =
            if (mark.name().isBlank()) label("unnamed", index + 1) else Component.literal(mark.name())

        private fun contains(rect: LocationTeleportRect, mouseX: Int, mouseY: Int): Boolean =
            rect.contains(mouseX.toDouble(), mouseY.toDouble())

        private fun hit(rect: LocationTeleportRect, e: MouseButtonEvent): Boolean = rect.contains(e.x(), e.y())

        private fun fill(graphics: GuiGraphicsExtractor, rect: LocationTeleportRect, color: Int) {
            graphics.fill(rect.x, rect.y, rect.right, rect.bottom, color)
        }
    }
}

internal fun parseLocationTeleportCoordinates(values: List<String>): List<Int?> = values.map { it.trim().toIntOrNull() }

internal class LocationTeleportBook {
    private class Snapshot(val marks: List<Mark>, val quickIndex: Int, val defensiveIndex: Int, val revision: Long)
    private data class Removal(val snapshot: Snapshot, val range: IntRange)

    private var snapshot: Snapshot? = null
    private var confirmation: Removal? = null
    private var pendingRemoval: Snapshot? = null
    private var dragAnchor: Int? = null

    val marks: List<Mark> get() = snapshot?.marks.orEmpty()
    val quickIndex: Int get() = snapshot?.quickIndex ?: -1
    val defensiveIndex: Int get() = snapshot?.defensiveIndex ?: -1
    val hasSnapshot: Boolean get() = snapshot != null
    val awaitingRemoval: Boolean get() = pendingRemoval != null
    val canUseIndices: Boolean get() = hasSnapshot && !awaitingRemoval
    val confirmingIndex: Int? get() = confirmation?.range?.first
    val revision: Long get() = snapshot?.revision ?: 0L
    val dragging: Boolean get() = dragAnchor != null
    var selectedRange: IntRange = IntRange.EMPTY
        private set
    val selectedIndex: Int? get() = selectedRange.firstOrNull()
    val multiSelected: Boolean get() = selectedRange.last > selectedRange.first

    fun setMarks(marks: List<Mark>, quickIndex: Int, defensiveIndex: Int, revision: Long = 0L) {
        val previousMarks = this.marks
        val previousIndex = selectedIndex
        val sameSnapshot = previousMarks == marks && this.revision == revision
        endDrag()
        cancelRemoval()
        pendingRemoval?.let { pending ->
            if (revision != pending.revision || marks != pending.marks) pendingRemoval = null
        }
        snapshot = Snapshot(marks.toList(), quickIndex, defensiveIndex, revision)
        selectedRange = when {
            !canUseIndices || previousIndex == null -> IntRange.EMPTY
            sameSnapshot -> selectedRange
            multiSelected -> IntRange.EMPTY
            else -> {
                val previousMark = previousMarks[previousIndex]
                if (previousMarks.count { it == previousMark } == 1 && marks.count { it == previousMark } == 1) {
                    marks.indexOf(previousMark).let { it..it }
                } else IntRange.EMPTY
            }
        }
    }

    fun select(index: Int) {
        if (!canUseIndices || index !in marks.indices) return
        cancelRemoval()
        dragAnchor = index
        selectedRange = index..index
    }

    fun extendDrag(index: Int): Boolean {
        val anchor = dragAnchor ?: return false
        if (!canUseIndices || index !in marks.indices) return false
        val range = minOf(anchor, index)..maxOf(anchor, index)
        if (range == selectedRange) return false
        selectedRange = range
        return true
    }

    fun endDrag() {
        dragAnchor = null
    }

    fun clearSelection() {
        endDrag()
        cancelRemoval()
        selectedRange = IntRange.EMPTY
    }

    fun beginRemoval(index: Int) {
        val current = snapshot ?: return
        endDrag()
        if (canUseIndices && selectedIndex == index) confirmation = Removal(current, selectedRange)
    }

    fun cancelRemoval() {
        confirmation = null
    }

    fun confirmRemoval(): Int? {
        val removal = confirmation ?: return null
        cancelRemoval()
        if (!canUseIndices || removal.snapshot !== snapshot || removal.range != selectedRange) return null
        pendingRemoval = removal.snapshot
        clearSelection()
        return removal.range.first
    }

    fun flagTarget(defensive: Boolean): Int? {
        if (!canUseIndices || multiSelected) return null
        val index = selectedIndex ?: return null
        return if (index == (if (defensive) defensiveIndex else quickIndex)) -1 else index
    }
}
