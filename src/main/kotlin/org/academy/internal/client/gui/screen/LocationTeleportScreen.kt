package org.academy.internal.client.gui.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.util.border
import org.academy.internal.client.gui.AcademyGuiFont
import org.academy.internal.client.gui.OperationGuideOverlay
import org.academy.internal.client.gui.layout.LocationTeleportDetailLayout
import org.academy.internal.client.gui.layout.LocationTeleportFormLayout
import org.academy.internal.client.gui.layout.LocationTeleportHeaderWidths
import org.academy.internal.client.gui.layout.LocationTeleportLayout
import org.academy.internal.client.gui.layout.LocationTeleportListLayout
import org.academy.internal.client.gui.layout.LocationTeleportPage
import org.academy.internal.client.gui.layout.LocationTeleportRect
import org.academy.internal.client.gui.layout.buildLocationTeleportLayout
import org.academy.internal.common.ability.teleport.skills.lv3.LocationTeleport
import org.academy.internal.common.skilldata.LocationTeleportData.Mark
import org.lwjgl.glfw.GLFW
import org.misaka.MisakaNetworkClient

class LocationTeleportScreen : UiScreen(label("title"), AcademyGuiFont.get()) {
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

    override fun onInit() {
        val firstInit = !::nameBox.isInitialized
        val name = if (firstInit) "" else nameBox.value
        val coordinates = coordinateBoxes.map { it.value }
        nameBox = input(label("name"), 64, name).also { it.setHint(label("name")) }
        coordinateBoxes = AXES.mapIndexed { axis, name ->
            // Do not let a length cap truncate a pasted invalid value into a valid coordinate.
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
        updateLayout()
    }

    override fun removed() {
        guide.reset()
        super.removed()
    }

    private fun input(name: Component, maxLength: Int, value: String): EditBox =
        addWidget(EditBox(font, 0, 0, 1, 10, name).also {
            it.isBordered = false
            it.setTextColor(TEXT)
            it.setTextShadow(false)
            it.setMaxLength(maxLength)
            it.value = value
        })

    private fun updateLayout() {
        val guideLabel = if (width < 350) Component.literal("?") else Component.translatable("screen.academy.operation_guide")
        val header = LocationTeleportHeaderWidths(font.width(label("refresh")) + 8,
            font.width(label("close")) + 8, font.width(guideLabel) + 20)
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
            box.y = frame.y + (frame.height - 8) / 2
            box.width = frame.width - padding - 4
        }
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        if (!::layout.isInitialized) return
        val panel = layout.panel
        if (layout.title.width <= 0 || panel.height < 48) return
        fill(graphics, panel, PANEL)
        fill(graphics, panel.copy(height = 1), FRAME)
        fill(graphics, panel.copy(y = panel.bottom - 1, height = 1), RULE)
        text(graphics, layout.title, title, TEXT, mouseX, mouseY)
        fill(graphics, layout.headerRule, RULE)
        fill(graphics, layout.footerRule, RULE)
        layout.splitRule?.let { fill(graphics, it, DIVIDER) }

        if (layout.restricted) {
            guide.reset()
            if (panel.height >= 66) {
                text(graphics, layout.title.copy(y = panel.y + 29), label("small_window"), MUTED, mouseX, mouseY)
            }
            action(graphics, layout.footerPrimary, label("close"), mouseX, mouseY)
            return
        }

        layout.refresh?.let { action(graphics, it, label("refresh"), mouseX, mouseY, quiet = true) }
        layout.close?.let { action(graphics, it, label("close"), mouseX, mouseY, quiet = true) }
        layout.tabs.getOrNull(0)?.let {
            action(graphics, it, label("marks"), mouseX, mouseY, selected = page == LocationTeleportPage.LIST)
            action(graphics, layout.tabs[1], label("details"), mouseX, mouseY, selected = page == LocationTeleportPage.DETAIL)
        }
        layout.marks?.let { renderMarks(graphics, it, mouseX, mouseY) }
        layout.detail?.let { renderDetail(graphics, it, mouseX, mouseY) }
        layout.form?.let { renderForm(graphics, it, mouseX, mouseY, a) }
        renderFooter(graphics, mouseX, mouseY)
        if (book.confirmingIndex != null) guide.reset()
        else guide.render(graphics, font, mouseX, mouseY, panel.right, layout.title.y, label("guide"))
    }

    private fun renderMarks(graphics: GuiGraphicsExtractor, list: LocationTeleportListLayout, mouseX: Int, mouseY: Int) {
        text(graphics, list.heading, label("marks"), TEXT, mouseX, mouseY)
        val hint = when {
            book.awaitingRemoval -> label("waiting_update")
            !book.hasSnapshot -> label("loading")
            book.marks.isEmpty() -> Component.translatable("academy.location_teleport.empty")
            else -> label("selection_hint")
        }

        val rows = list.rows
        val visible = minOf(list.visibleRows, book.marks.size - scroll)
        graphics.enableScissor(rows.x, rows.y, rows.right, rows.bottom)
        for (slot in 0 until visible) {
            val index = scroll + slot
            val mark = book.marks.getOrNull(index) ?: break
            val row = list.row(slot)
            val selected = index == book.selectedIndex
            val hovered = book.canUseIndices && contains(row, mouseX, mouseY)
            fill(graphics, row, when {
                hovered -> HOVER
                selected -> SELECTED
                else -> ROW
            })
            if (selected) graphics.fill(row.x, row.y, row.x + 1, row.bottom, FRAME)
            val name = displayName(mark, index)
            val flags = when {
                index == book.quickIndex && index == book.defensiveIndex -> label("row_both")
                index == book.quickIndex -> label("row_quick")
                index == book.defensiveIndex -> label("row_defensive")
                else -> null
            }
            val content = row.inset(5, 0).copy(y = baseline(row), height = 10)
            val flagsWidth = flags?.let { font.width(it) + 8 } ?: 0
            val nameFrame = content.copy(width = content.width - flagsWidth)
            text(graphics, nameFrame, name, if (book.canUseIndices) TEXT else MUTED, mouseX, mouseY)
            if (flags != null) {
                val flagX = nameFrame.x + font.width(clipped(name.string, nameFrame.width)) + 8
                text(graphics, content.copy(x = flagX, width = content.right - flagX), flags, MUTED, mouseX, mouseY)
            }
        }
        graphics.disableScissor()
        text(graphics, list.hint(visible), hint, MUTED, mouseX, mouseY)

        val maxScroll = maxScroll(list)
        if (maxScroll > 0) {
            val track = list.track
            val thumb = (track.height * list.visibleRows / book.marks.size).coerceIn(8, track.height)
            fill(graphics, track, SECTION)
            fill(graphics, track.copy(y = track.y + (track.height - thumb) * scroll / maxScroll, height = thumb), MUTED)
        }
    }

    private fun renderDetail(graphics: GuiGraphicsExtractor, detail: LocationTeleportDetailLayout, mouseX: Int, mouseY: Int) {
        val index = book.selectedIndex
        val mark = index?.let { book.marks[it] }
        if (index == null || mark == null) {
            val status = if (book.awaitingRemoval) "waiting_update" else if (!book.hasSnapshot) "loading" else "select_mark"
            text(graphics, detail.name, label(status), MUTED, mouseX, mouseY)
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
        val xyz = "X ${mark.x()}   Y ${mark.y()}   Z ${mark.z()}"
        fill(graphics, detail.coordinates, ROW)
        val content = rowText(detail.coordinates)
        val scale = minOf(1f, content.width.toFloat() / font.width(xyz))
        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(content.x.toFloat(), content.y + (1 - scale) * font.lineHeight / 2)
        pose.scale(scale, scale)
        graphics.text(font, xyz, 0, 0, TEXT, false)
        pose.popMatrix()
        if (scale < 1f && contains(detail.coordinates, mouseX, mouseY)) {
            graphics.setTooltipForNextFrame(font, Component.literal(xyz), mouseX, mouseY)
        }
        fill(graphics, detail.separator, DIVIDER)
        detailRow(graphics, detail.quick, flagLabel("quick", index == book.quickIndex), mouseX, mouseY, interactive = true)
        detailRow(graphics, detail.defensive, flagLabel("defensive", index == book.defensiveIndex), mouseX, mouseY, interactive = true)
        if (book.confirmingIndex == index) {
            action(graphics, detail.removalActions[0], label("confirm_remove"), mouseX, mouseY)
            action(graphics, detail.removalActions[1], Component.translatable("gui.cancel"), mouseX, mouseY, quiet = true)
        } else {
            action(graphics, detail.remove, label("remove"), mouseX, mouseY, quiet = true, leftAligned = true)
        }
    }

    private fun flagLabel(key: String, selected: Boolean): Component =
        label("flag_state", label(key), label(if (selected) "flag_set" else "flag_unset"))

    private fun detailRow(
        graphics: GuiGraphicsExtractor, bounds: LocationTeleportRect, value: Component,
        mouseX: Int, mouseY: Int, interactive: Boolean = false
    ) {
        fill(graphics, bounds, if (interactive && contains(bounds, mouseX, mouseY)) HOVER else ROW)
        text(graphics, rowText(bounds), value, TEXT, mouseX, mouseY)
    }

    private fun baseline(bounds: LocationTeleportRect): Int = bounds.y + (bounds.height - font.lineHeight) / 2

    private fun rowText(bounds: LocationTeleportRect): LocationTeleportRect =
        bounds.inset(4, 0).copy(y = baseline(bounds), height = font.lineHeight)

    private fun renderForm(graphics: GuiGraphicsExtractor, form: LocationTeleportFormLayout, mouseX: Int, mouseY: Int, a: Float) {
        text(graphics, form.heading, label("form_title"), TEXT, mouseX, mouseY)
        action(graphics, form.mode[0], label("current_position"), mouseX, mouseY, selected = useCurrent)
        action(graphics, form.mode[1], label("manual_coordinates"), mouseX, mouseY, selected = !useCurrent)
        renderInput(graphics, form.name, nameBox, mouseX, mouseY, a)
        if (!useCurrent) {
            form.coordinates.forEachIndexed { axis, frame ->
                renderInput(graphics, frame, coordinateBoxes[axis], mouseX, mouseY, a, AXES[axis], axis in invalidAxes)
            }
            if (invalidAxes.isNotEmpty()) text(graphics, form.error, label("invalid_coordinates"), ERROR, mouseX, mouseY)
        }
    }

    private fun renderInput(
        graphics: GuiGraphicsExtractor, bounds: LocationTeleportRect, box: EditBox,
        mouseX: Int, mouseY: Int, a: Float, axis: String? = null, invalid: Boolean = false
    ) {
        val edge = if (invalid) ERROR else if (box.isFocused) TEXT else RULE
        surface(graphics, bounds, if (box.isFocused) HOVER else SECTION, edge)
        if (axis != null) graphics.text(font, axis, bounds.x + 5, box.y, if (invalid) ERROR else MUTED, false)
        val content = bounds.inset(2, 1)
        graphics.enableScissor(content.x, content.y, content.right, content.bottom)
        box.extractRenderState(graphics, mouseX, mouseY, a)
        graphics.disableScissor()
    }

    private fun renderFooter(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val adding = layout.form != null
        val secondary = if (adding) Component.translatable("gui.cancel") else label("add")
        layout.footerSecondary?.let {
            action(graphics, it, secondary, mouseX, mouseY, enabled = adding || !book.awaitingRemoval,
                quiet = true, leftAligned = true)
        }
        action(graphics, layout.footerPrimary, label(if (adding) "save" else "teleport"), mouseX, mouseY,
            enabled = adding || book.selectedIndex != null, primary = true)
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
        val x = if (leftAligned) bounds.x else bounds.x + (bounds.width - font.width(text)) / 2
        graphics.text(font, text, x, baseline(bounds), color, false)
        if (hovered && text != label.string) graphics.setTooltipForNextFrame(font, label, mouseX, mouseY)
    }

    private fun controlSurface(
        graphics: GuiGraphicsExtractor, bounds: LocationTeleportRect, enabled: Boolean,
        selected: Boolean, hovered: Boolean, primary: Boolean = false
    ) {
        val color = when {
            selected -> SELECTED
            hovered -> HOVER
            primary && enabled -> ROW
            else -> SECTION
        }
        val edge = when {
            !enabled -> RULE
            selected -> TEXT
            hovered || primary -> MUTED
            else -> RULE
        }
        surface(graphics, bounds, color, edge)
    }

    private fun text(
        graphics: GuiGraphicsExtractor, frame: LocationTeleportRect, label: Component,
        color: Int, mouseX: Int, mouseY: Int
    ) {
        val text = clipped(label.string, frame.width)
        graphics.text(font, text, frame.x, frame.y, color, false)
        if (text != label.string && contains(frame, mouseX, mouseY)) {
            graphics.setTooltipForNextFrame(font, label, mouseX, mouseY)
        }
    }

    private fun clipped(text: String, width: Int): String {
        if (font.width(text) <= width) return text
        val available = width - font.width("…")
        return if (available < 0) "" else font.plainSubstrByWidth(text, available) + "…"
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true
        if (e.button() != 0 || !::layout.isInitialized) return super.mouseClicked(e, isDoubleClick)
        if (layout.restricted) {
            if (layout.panel.height >= 48 && hit(layout.footerPrimary, e)) {
                onClose()
                return true
            }
            return super.mouseClicked(e, isDoubleClick)
        }
        if (layout.close?.let { hit(it, e) } == true) {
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
                hit(form.mode[0], e) -> setSaveMode(true)
                hit(form.mode[1], e) -> setSaveMode(false)
                secondary -> changePage(returnPage)
                primary -> saveMark()
                else -> return super.mouseClicked(e, isDoubleClick)
            }
            return true
        }

        val index = layout.marks?.rowAt(e.x(), e.y())?.let { scroll + it }
        if (index != null && index in book.marks.indices && book.canUseIndices) {
            book.select(index)
            return true
        }
        val detail = layout.detail
        val selectedIndex = book.selectedIndex
        if (detail != null && selectedIndex != null && hit(detail.remove, e)) {
            if (book.confirmingIndex == null) {
                book.beginRemoval(selectedIndex)
            } else if (hit(detail.removalActions[0], e)) {
                book.confirmRemoval()?.let { MisakaNetworkClient.send(LocationTeleport.RemoveMarkPacket(it)) }
            } else {
                book.cancelRemoval()
            }
            guide.reset()
            return true
        }
        book.cancelRemoval()
        when {
            layout.tabs.getOrNull(0)?.let { hit(it, e) } == true -> changePage(LocationTeleportPage.LIST)
            layout.tabs.getOrNull(1)?.let { hit(it, e) } == true -> changePage(LocationTeleportPage.DETAIL)
            secondary -> if (!book.awaitingRemoval) {
                returnPage = page
                changePage(LocationTeleportPage.ADD)
            }
            layout.refresh?.let { hit(it, e) } == true -> requestMarks()
            primary -> selectedIndex?.let {
                MisakaNetworkClient.send(LocationTeleport.TeleportToMarkPacket(it))
                onClose() // Preserve the existing cast flow, not a result acknowledgement.
            }
            selectedIndex != null && detail != null && hit(detail.quick, e) -> selectFlag(false)
            selectedIndex != null && detail != null && hit(detail.defensive, e) -> selectFlag(true)
            else -> return super.mouseClicked(e, isDoubleClick)
        }
        return true
    }

    private fun clickInput(frame: LocationTeleportRect, box: EditBox, e: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!hit(frame, e)) return false
        if (!super.mouseClicked(e, doubleClick)) {
            // Padding and the axis label are part of the visible field as well.
            focused = box
        }
        return true
    }

    private fun clearInputFocus() {
        clearFocus()
        setDragging(false)
    }

    override fun keyPressed(e: KeyEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureKeyboard()) return true
        if (e.key() == GLFW.GLFW_KEY_ESCAPE && ::layout.isInitialized && !layout.restricted) {
            if (page == LocationTeleportPage.ADD) {
                changePage(returnPage)
                return true
            }
            if (book.confirmingIndex != null) {
                book.cancelRemoval()
                return true
            }
        }
        return super.keyPressed(e)
    }

    private fun changePage(page: LocationTeleportPage) {
        if (this.page == page) return
        this.page = page
        book.cancelRemoval()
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
        // Collapse the form, but keep the draft and let setMarks alone change the visible list.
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
            if (scroll != old) book.cancelRemoval()
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    private fun maxScroll(list: LocationTeleportListLayout): Int = (book.marks.size - list.visibleRows).coerceAtLeast(0)

    private fun clampScroll() {
        layout.marks?.let { scroll = scroll.coerceIn(0, maxScroll(it)) }
    }

    fun setMarks(marks: List<Mark>, quickMarkIndex: Int, defensiveMarkIndex: Int) {
        book.setMarks(marks, quickMarkIndex, defensiveMarkIndex)
        if (::layout.isInitialized) clampScroll()
    }

    private companion object {
        private val AXES = listOf("X", "Y", "Z")
        private const val PANEL = 0x80000000.toInt()
        private const val SECTION = 0x38000000
        private const val ROW = 0x40000000
        private const val HOVER = 0x18FFFFFF
        private const val SELECTED = 0x28000000
        private const val FRAME = 0xC8FFFFFF.toInt()
        private const val RULE = 0x5EFFFFFF
        private const val DIVIDER = 0x38FFFFFF
        private const val TEXT = 0xFFFFFFFF.toInt()
        private const val MUTED = 0xC4FFFFFF.toInt()
        private const val DISABLED = 0x66FFFFFF
        private const val ERROR = 0xFFFFB278.toInt()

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

        private fun surface(graphics: GuiGraphicsExtractor, rect: LocationTeleportRect, color: Int, edge: Int) {
            fill(graphics, rect, color)
            border(graphics, rect.x, rect.y, rect.width, rect.height, edge)
        }
    }
}

internal fun parseLocationTeleportCoordinates(values: List<String>): List<Int?> = values.map { it.trim().toIntOrNull() }

internal class LocationTeleportBook {
    private class Snapshot(val marks: List<Mark>, val quickIndex: Int, val defensiveIndex: Int)
    private data class Removal(val snapshot: Snapshot, val index: Int)
    private data class PendingRemoval(val mark: Mark, val oldOccurrences: Int)

    private var snapshot: Snapshot? = null
    private var confirmation: Removal? = null
    private var pendingRemoval: PendingRemoval? = null

    val marks: List<Mark> get() = snapshot?.marks.orEmpty()
    val quickIndex: Int get() = snapshot?.quickIndex ?: -1
    val defensiveIndex: Int get() = snapshot?.defensiveIndex ?: -1
    val hasSnapshot: Boolean get() = snapshot != null
    val awaitingRemoval: Boolean get() = pendingRemoval != null
    val canUseIndices: Boolean get() = hasSnapshot && !awaitingRemoval
    val confirmingIndex: Int? get() = confirmation?.index
    var selectedIndex: Int? = null
        private set

    fun setMarks(marks: List<Mark>, quickIndex: Int, defensiveIndex: Int) {
        val previousMarks = this.marks
        val previousIndex = selectedIndex
        cancelRemoval()
        // A refresh, save, or flag sync may already be in flight. A sync still showing all
        // occurrences of the deleted mark does not make the old server indices safe again.
        pendingRemoval?.let { pending ->
            if (marks.count { it == pending.mark } < pending.oldOccurrences) pendingRemoval = null
        }
        snapshot = Snapshot(marks.toList(), quickIndex, defensiveIndex)
        selectedIndex = when {
            !canUseIndices || previousIndex == null -> null
            previousMarks == marks -> previousIndex
            else -> {
                val previousMark = previousMarks[previousIndex]
                if (previousMarks.count { it == previousMark } == 1 && marks.count { it == previousMark } == 1) {
                    marks.indexOf(previousMark)
                } else null
            }
        }
    }

    fun select(index: Int) {
        cancelRemoval()
        if (canUseIndices && index in marks.indices) selectedIndex = index
    }

    fun beginRemoval(index: Int) {
        val current = snapshot ?: return
        if (canUseIndices && selectedIndex == index) confirmation = Removal(current, index)
    }

    fun cancelRemoval() {
        confirmation = null
    }

    fun confirmRemoval(): Int? {
        val removal = confirmation ?: return null
        cancelRemoval()
        if (!canUseIndices || removal.snapshot !== snapshot || removal.index != selectedIndex) return null
        val mark = removal.snapshot.marks[removal.index]
        pendingRemoval = PendingRemoval(mark, removal.snapshot.marks.count { it == mark })
        selectedIndex = null
        return removal.index
    }

    fun flagTarget(defensive: Boolean): Int? {
        if (!canUseIndices) return null
        val index = selectedIndex ?: return null
        return if (index == (if (defensive) defensiveIndex else quickIndex)) -1 else index
    }
}
