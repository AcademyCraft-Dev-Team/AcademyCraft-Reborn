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
        val wide = buildLocationTeleportLayout(854, 480, LocationTeleportPage.LIST)
        assertEquals(LocationTeleportRect(217, 122, 420, 236), wide.panel)
        assertTrue(wide.marks!!.panel.right < wide.detail!!.panel.x)
        assertEquals(3, wide.detail.coordinates.size)
        assertEquals(4, wide.footer.size)

        val list = buildLocationTeleportLayout(328, 220, LocationTeleportPage.LIST)
        val detail = buildLocationTeleportLayout(328, 220, LocationTeleportPage.DETAIL)
        val add = buildLocationTeleportLayout(328, 220, LocationTeleportPage.ADD)
        assertEquals(2, list.tabs.size)
        assertTrue(list.marks != null && list.detail == null)
        assertTrue(detail.marks == null && detail.detail != null)
        assertEquals(3, add.form!!.coordinates.size)
        assertTrue(add.form.error.bottom < add.footer[0].y)
    }

    @Test
    fun `reflection filter shows both exception lists only when they fit`() {
        val compact = buildReflectionFilterLayout(366, 218)
        assertTrue(compact.narrow)
        assertEquals(2, compact.ruleTabs.size)
        assertEquals(1, compact.rulePanes.size)
        assertTrue(compact.effects.viewport.right < compact.rulePanes.single().list.viewport.x)
        val wide = buildReflectionFilterLayout(854, 480)
        assertFalse(wide.narrow)
        assertEquals(2, wide.rulePanes.size)
        assertEquals(520, wide.panel.width)
        assertEquals(260, wide.panel.height)
        val list = wide.effects
        val first = list.row(0)!!
        assertEquals(0, list.rowAt(first.x.toDouble(), first.y.toDouble()))
        assertEquals(null, list.rowAt(first.x.toDouble(), first.bottom.toDouble()))
        assertEquals(0x60FFFFFF, fill(wide.root, "title_divider").color)
    }

    @Test
    fun `precision chrome reserves separate slots guide tools and save`() {
        for (width in listOf(350, 480, 720)) {
            val panel = ProgramEditorBounds(2, 2, width, 220)
            val chrome = buildPrecisionEditorChrome(panel, 10, 100)
            assertEquals(10, chrome.slots.size)
            assertTrue(chrome.slots.last().right <= chrome.tools.first().bounds.x)
            assertTrue(chrome.more.right <= panel.right - 100)
            assertTrue(chrome.status.right < chrome.save.x)
            assertTrue(chrome.save.bottom <= chrome.footer.bottom)
        }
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
