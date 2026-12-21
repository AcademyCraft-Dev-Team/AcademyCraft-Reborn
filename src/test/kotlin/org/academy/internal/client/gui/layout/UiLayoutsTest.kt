package org.academy.internal.client.gui.layout

import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.gui.widget.WidgetContainer
import net.minecraft.world.level.ChunkPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import org.academy.internal.client.gui.screen.LocationTeleportBook
import org.academy.internal.client.gui.screen.parseLocationTeleportCoordinates
import org.academy.internal.common.skilldata.LocationTeleportData.Mark
import org.academy.internal.gui.map.ChunkMapSelection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UiLayoutsTest {

    @Test
    fun `location mark book keeps details and actions within the panel`() {
        val header = LocationTeleportHeaderWidths(refresh = 78, close = 34, guide = 104)
        val wide = buildLocationTeleportLayout(427, 240, LocationTeleportPage.LIST, header)
        val listPane = wide.marks!!
        val detailPane = wide.detail!!
        assertTrue(listPane.panel.width > detailPane.panel.width * 2)
        assertEquals(listPane.panel.right, wide.splitRule!!.x)
        assertEquals(wide.splitRule.right, detailPane.panel.x)
        assertTrue(wide.title.right < wide.refresh!!.x && wide.refresh.right < wide.close!!.x)
        assertEquals(wide.panel.right - header.guide, wide.close!!.right)
        assertTrue(detailPane.dimension.bottom < detailPane.coordinates.y)
        assertTrue(detailPane.coordinates.bottom < detailPane.quick.y)
        assertTrue(detailPane.quick.bottom < detailPane.defensive.y)
        assertTrue(detailPane.defensive.bottom < detailPane.remove.y)
        assertTrue(detailPane.remove.bottom <= wide.footerRule.y)
        assertTrue(wide.footerSecondary!!.right < wide.footerPrimary.x)
        assertEquals(0, listPane.rowAt(listPane.row(0).x.toDouble(), listPane.row(0).y.toDouble()))
        assertEquals(null, listPane.rowAt(listPane.row(0).x.toDouble(), listPane.row(0).bottom.toDouble()))
        assertTrue(listPane.hint(listPane.visibleRows).bottom <= wide.footerRule.y)

        val compactHeader = header.copy(guide = 24)
        val list = buildLocationTeleportLayout(328, 196, LocationTeleportPage.LIST, compactHeader)
        val detail = buildLocationTeleportLayout(328, 196, LocationTeleportPage.DETAIL, compactHeader)
        val add = buildLocationTeleportLayout(328, 196, LocationTeleportPage.ADD, compactHeader)
        assertEquals(2, list.tabs.size)
        assertTrue(list.marks != null && list.detail == null)
        assertTrue(detail.marks == null && detail.detail != null)
        assertTrue(detail.detail!!.remove.bottom <= detail.footerRule.y)
        assertEquals(detail.detail.remove.x, detail.detail.removalActions.first().x)
        assertEquals(detail.detail.remove.right, detail.detail.removalActions.last().right)
        assertEquals(3, add.form!!.coordinates.size)
        assertTrue(add.form.error.bottom < add.footerRule.y)
        assertEquals(null, add.refresh)
        assertTrue(buildLocationTeleportLayout(210, 146, LocationTeleportPage.LIST, compactHeader).restricted)
    }

    @Test
    fun `reflection filter keeps the library wide and switches lists when they do not fit`() {
        for ((width, height) in listOf(328 to 196, 366 to 218, 427 to 240, 854 to 480)) {
            val guideWidth = if (width < 350) 26 else 104
            val layout = buildReflectionFilterLayout(width, height, guideWidth)
            val body = layout.body!!
            val narrow = width < 390
            assertEquals(narrow, body.narrow)
            assertEquals(if (narrow) 1 else 2, body.rulePanes.size)
            assertEquals(if (narrow) 2 else 0, body.ruleTabs.size)
            assertEquals(layout.panel.right - guideWidth, body.headerNote.right)
            assertTrue(layout.title.right < body.headerNote.x)
            assertTrue(body.modes.last().bottom <= body.modeDescription.y)
            assertTrue(body.modeDescription.bottom <= body.forcedMovement.y)
            assertTrue(body.forcedMovement.bottom < body.bodyRule.y)
            assertTrue(body.search.bottom <= body.effects.viewport.y)
            assertEquals(3, body.libraryTabs.size)
            assertTrue(body.libraryTabs.last().bottom <= body.search.y)
            assertTrue(body.effects.viewport.right < body.splitRule.x)
            assertTrue(body.effects.viewport.width > body.rulePanes.sumOf { it.list.viewport.width })
            val first = body.effects.row(0)!!
            assertEquals(0, body.effects.rowAt(first.x.toDouble(), first.y.toDouble()))
            assertEquals(null, body.effects.rowAt(first.x.toDouble(), first.bottom.toDouble()))
            assertEquals(24 - body.effects.visibleRows, body.effects.maxScroll(24))
            assertEquals(null, body.effects.row(body.effects.visibleRows))
            assertTrue(body.effects.viewport.bottom < body.addButtons.first().y)
            assertTrue(body.addButtons.first().bottom < layout.footerRule.y)
            assertEquals(3, body.fieldAddButtons.size)
            assertTrue(body.effects.viewport.bottom < body.fieldAddButtons.first().y)
            assertTrue(body.fieldAddButtons.all { it.bottom < layout.footerRule.y && it.width >= 36 })
            assertTrue(body.fieldAddButtons.last().right < body.splitRule.x)
            assertTrue(body.fieldAddButtons.zipWithNext().all { (a, b) -> a.right < b.x })
            for (pane in body.rulePanes) {
                assertTrue(pane.heading.bottom <= pane.policy.y)
                assertTrue(pane.policy.bottom <= pane.list.viewport.y)
                assertTrue(pane.list.viewport.bottom < pane.remove.y)
                assertTrue(pane.remove.bottom < layout.footerRule.y)
                assertTrue(pane.remove.right < layout.panel.right)
            }
            assertTrue(layout.footerNote.right < layout.done.x)
            assertTrue(layout.done.bottom < layout.panel.bottom)
        }
        val restricted = buildReflectionFilterLayout(210, 146, 26)
        assertEquals(null, restricted.body)
        assertTrue(restricted.done.bottom < restricted.panel.bottom)
    }

    @Test
    fun `precision chrome reserves separate slots guide tools and save`() {
        for ((width, height) in listOf(206 to 142, 324 to 192, 362 to 214, 423 to 236, 850 to 476)) {
            val panel = ProgramEditorBounds(2, 2, width, height)
            val guide = 22
            val chrome = buildPrecisionEditorChrome(panel, 10, guide, 158)
            assertEquals(10, chrome.slots.size)
            assertTrue(chrome.slots.first().x >= panel.x)
            assertTrue(chrome.slots.all { it.width >= 12 && it.right <= panel.right })
            assertTrue(chrome.slots.zipWithNext().all { (a, b) -> a.right < b.x })
            assertTrue(chrome.title.right <= chrome.tools.first().bounds.x)
            if (width < 350) assertTrue(chrome.title.bottom < chrome.slots.first().y)
            else if (width < 430) assertTrue(chrome.slots.last().bottom < chrome.headerRule.y)
            else assertTrue(chrome.title.right < chrome.slots.first().x &&
                chrome.slots.last().right <= chrome.tools.first().bounds.x)
            assertTrue(chrome.more.right <= panel.right - guide)
            assertTrue(chrome.slots.last().bottom < chrome.headerRule.y)
            assertEquals(width < 350, chrome.compactLeft)
            assertEquals(width < 390, chrome.compactRight)
            assertTrue(chrome.palette.right < chrome.canvas.x)
            assertTrue(chrome.canvas.right < chrome.inspector.x)
            assertTrue(chrome.canvasCaption.bottom < chrome.canvas.y)
            assertTrue(chrome.canvas.width > panel.width / 2 || width in 390..500)
            assertTrue(chrome.canvas.bottom < chrome.footer.y)
            assertTrue(chrome.menu.y >= chrome.headerRule.bottom && chrome.menu.bottom <= chrome.footer.y)
            assertTrue(chrome.status.right < chrome.save.x)
            assertTrue(chrome.save.bottom <= chrome.footer.bottom)
        }

        // Wide screen supports manually collapsing either or both sidebars to expand the canvas
        val widePanel = ProgramEditorBounds(2, 2, 850, 476)
        val expanded = buildPrecisionEditorChrome(widePanel, 10, 22, 158, collapseLeft = false, collapseRight = false)
        val leftHidden = buildPrecisionEditorChrome(widePanel, 10, 22, 158, collapseLeft = true, collapseRight = false)
        val bothHidden = buildPrecisionEditorChrome(widePanel, 10, 22, 158, collapseLeft = true, collapseRight = true)
        assertFalse(expanded.compactLeft)
        assertFalse(expanded.compactRight)
        assertFalse(bothHidden.compactLeft)
        assertFalse(bothHidden.compactRight)
        assertEquals(18, leftHidden.palette.width)
        assertEquals(expanded.inspector.width, leftHidden.inspector.width)
        assertTrue(leftHidden.canvas.width > expanded.canvas.width + 100)
        assertEquals(18, bothHidden.palette.width)
        assertEquals(18, bothHidden.inspector.width)
        assertTrue(bothHidden.canvas.width > leftHidden.canvas.width + 100)
        assertEquals(bothHidden.canvas.x, bothHidden.canvasCaption.x)
        assertEquals(bothHidden.canvas.width, bothHidden.canvasCaption.width)
    }

    @Test
    fun `program editor variants keep responsive rails`() {
        val compact = buildProgramEditorLayout(ProgramEditorVariant.COMPACT)
        place(compact.root, 480f, 360f)
        assertEquals(18f, compact.palette.width)
        assertEquals(18f, compact.inspector.width)
        assertTrue(compact.canvas.width >= 40f)

        val wide = buildProgramEditorLayout(ProgramEditorVariant.WIDE)
        place(wide.root, 1000f, 640f)
        assertEquals(112f, wide.palette.width)
        assertEquals(128f, wide.inspector.width)
        assertTrue(wide.canvas.width >= 40f)

        assertEquals(0xD9FFFFFF.toInt(), fill(wide.root, "border_top").color)
        assertEquals(0xD9FFFFFF.toInt(), fill(wide.root, "border_bottom").color)
        assertEquals(0x55FFFFFF, fill(wide.root, "border_left").color)
        assertEquals(0x55FFFFFF, fill(wide.root, "border_right").color)
        assertEquals(0x80FFFFFF.toInt(), fill(wide.root, "title_divider").color)
        assertEquals(0xFFFF6C00.toInt(), fill(wide.root, "title_accent").color)
    }

    @Test
    fun `complex chunk selection reuses its preview and keeps destination while editing A`() {
        val overworld = ResourceKey.create(Registries.DIMENSION, Identifier.parse("minecraft:overworld"))
        val nether = ResourceKey.create(Registries.DIMENSION, Identifier.parse("minecraft:the_nether"))
        val selection = ChunkMapSelection()
        val start = ChunkMapSelection.candidate(selection.source(), overworld, ChunkMapSelection.Edit.REPLACE,
            ChunkPos(1, 1), ChunkPos(0, 0), 5)
        assertTrue(selection.apply(start))
        val anchor = ChunkMapSelection.Anchor(nether, ChunkPos(9, 9))
        assertTrue(selection.setTarget(anchor))
        val union = ChunkMapSelection.candidate(selection.source(), overworld, ChunkMapSelection.Edit.UNION,
            ChunkPos(2, 0), ChunkPos(1, 0), 5)
        assertEquals(5, union.replacement().chunks().size)
        assertTrue(selection.apply(union))
        assertEquals(union.replacement(), selection.source())
        val wrongDimension = ChunkMapSelection.candidate(selection.source(), nether, ChunkMapSelection.Edit.TOGGLE,
            ChunkPos(0, 0), ChunkPos(0, 0), 5)
        assertEquals(ChunkMapSelection.Rejection.WRONG_DIMENSION, wrongDimension.rejection())
        assertFalse(selection.apply(wrongDimension))
        val subtract = ChunkMapSelection.candidate(selection.source(), overworld, ChunkMapSelection.Edit.SUBTRACT,
            ChunkPos(1, 1), ChunkPos(-10000, -10000), 5)
        assertTrue(selection.apply(subtract))
        assertEquals(setOf(ChunkPos(2, 0)), selection.source().chunks())
        assertEquals(anchor, selection.target())
        for ((x, valid) in listOf(65 to true, 66 to false)) {
            val point = ChunkPos(x, 0)
            val toggle = ChunkMapSelection.candidate(selection.source(), overworld, ChunkMapSelection.Edit.TOGGLE,
                point, point, 5)
            assertEquals(valid, toggle.valid())
        }
    }

    @Test
    fun `tag panes share the full width and keep their own controls at the minimum size`() {
        for ((width, height) in listOf(248 to 196, 328 to 196, 366 to 218, 427 to 240, 854 to 480)) {
            val layout = buildReflectionFilterLayout(width, height, 26)
            val body = layout.body!!
            assertTrue(body.search.right < body.tagRefresh.x)
            assertEquals(2, body.tagPanes.size)
            assertEquals(layout.done.right, body.tagPanes.last().list.viewport.right)
            assertTrue(body.tagPanes.first().list.viewport.right < body.tagPanes.last().list.viewport.x)
            for (pane in body.tagPanes) {
                assertTrue(pane.heading.hasArea && pane.heading.y >= body.tagRefresh.bottom)
                assertTrue(pane.heading.bottom <= pane.list.viewport.y || pane.heading.right < pane.action.x)
                assertTrue(pane.list.visibleRows >= 1)
                assertTrue(pane.list.viewport.bottom < pane.action.y)
                assertTrue(pane.action.x >= pane.list.viewport.x)
                assertEquals(pane.list.viewport.right, pane.action.right)
                assertTrue(pane.action.bottom < layout.footerRule.y)
            }
        }
    }

    @Test
    fun `mark deletion is bound to a snapshot and coordinates reject invalid integers`() {
        val first = Mark("First", "minecraft:overworld", 1, 2, 3)
        val second = Mark("Second", "minecraft:the_nether", 4, 5, 6)
        val book = LocationTeleportBook()
        book.setMarks(listOf(first, second), -1, -1)
        book.select(1)
        book.beginRemoval(1)
        book.setMarks(listOf(second, first), -1, -1)
        assertEquals(null, book.confirmRemoval())
        book.beginRemoval(0)
        assertEquals(0, book.confirmRemoval())
        book.setMarks(listOf(second, first), -1, -1)
        assertFalse(book.canUseIndices)
        book.setMarks(listOf(first), -1, -1)
        assertTrue(book.canUseIndices)
        assertEquals(listOf(-27, null, null), parseLocationTeleportCoordinates(listOf(" -27 ", "", "2147483648")))
    }

    @Test
    fun `holding the pointer through scrolling selects and shrinks a range of duplicate marks`() {
        val marks = List(15) { Mark("death", "minecraft:overworld", 1, 2, 3) }
        val book = LocationTeleportBook()
        book.setMarks(marks, 1, 4, 20)
        book.select(3)
        assertTrue(book.extendDrag(12))
        assertEquals(3..12, book.selectedRange)
        assertEquals(null, book.flagTarget(false))
        assertTrue(book.extendDrag(1))
        assertEquals(1..3, book.selectedRange)
        book.endDrag()
        assertFalse(book.extendDrag(8))
        book.beginRemoval(1)
        assertEquals(1, book.confirmRemoval())
        assertFalse(book.canUseIndices)
        book.setMarks(marks, 1, 4, 20)
        assertFalse(book.canUseIndices)
        book.setMarks(marks.drop(3), -1, 1, 21)
        assertTrue(book.canUseIndices)
        assertTrue(book.selectedRange.isEmpty())
        book.select(1)
        book.extendDrag(5)
        book.beginRemoval(1)
        book.setMarks(marks.drop(3), -1, 1, 22)
        assertEquals(null, book.confirmRemoval())
        assertTrue(book.selectedRange.isEmpty())
    }

    private fun fill(root: Widget, name: String): FillWidget {
        val widget = find(root, name)
        assertTrue(widget is FillWidget, "expected '$name' to be a FillWidget")
        return widget as FillWidget
    }

    private fun place(root: Widget, width: Float, height: Float) {
        root.measure(
            MeasureSpec(MeasureSpec.Mode.EXACTLY, width),
            MeasureSpec(MeasureSpec.Mode.EXACTLY, height)
        )
        root.layout(0f, 0f, width, height)
    }

    private fun find(root: Widget, name: String): Widget? {
        if (root.name == name) return root
        if (root !is WidgetContainer) return null
        for (child in root.children.values) {
            find(child, name)?.let { return it }
        }
        return null
    }
}
