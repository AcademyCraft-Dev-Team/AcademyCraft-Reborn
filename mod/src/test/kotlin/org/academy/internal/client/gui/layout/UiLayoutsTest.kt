package org.academy.internal.client.gui.layout

import org.academy.api.client.gui.layout.ProgramEditorVariant
import org.academy.api.client.gui.layout.buildProgramEditorLayout
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.internal.client.gui.screen.LocationTeleportBook
import org.academy.internal.client.gui.screen.parseLocationTeleportCoordinates
import org.academy.internal.common.skilldata.LocationTeleportData.Mark
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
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
        assertEquals(0, requireNotNull(listPane.rowAt(listPane.row(0).x.toDouble(), listPane.row(0).y.toDouble())))
        assertNull(listPane.rowAt(listPane.row(0).x.toDouble(), listPane.row(0).bottom.toDouble()))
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
        assertNull(add.refresh)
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
            assertEquals(0, requireNotNull(body.effects.rowAt(first.x.toDouble(), first.y.toDouble())))
            assertNull(body.effects.rowAt(first.x.toDouble(), first.bottom.toDouble()))
            assertEquals(24 - body.effects.visibleRows, body.effects.maxScroll(24))
            assertNull(body.effects.row(body.effects.visibleRows))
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
        assertNull(restricted.body)
        assertTrue(restricted.done.bottom < restricted.panel.bottom)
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
        assertNull(book.confirmRemoval())
        book.beginRemoval(0)
        assertEquals(0, requireNotNull(book.confirmRemoval()))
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
        assertNull(book.flagTarget(false))
        assertTrue(book.extendDrag(1))
        assertEquals(1..3, book.selectedRange)
        book.endDrag()
        assertFalse(book.extendDrag(8))
        book.beginRemoval(1)
        assertEquals(1, requireNotNull(book.confirmRemoval()))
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
        assertNull(book.confirmRemoval())
        assertTrue(book.selectedRange.isEmpty())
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
