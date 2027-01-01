package org.academy.api.client.gui.widget

import com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiClock
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.render.*
import org.academy.api.client.gui.text.record.TextBlobRecord
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FixedRowReplayTest {
    private class Row : ButtonWidget() {
        var recordings = 0
        var releases = 0
        var moves = 0
        var onPress: () -> Unit = {}

        init {
            lp { size(80f, 16f) }
            background = ColorDrawable(-1)
        }

        override fun drawLocal(context: Canvas) {
            recordings++
            super.drawLocal(context)
        }

        override fun onMouseMoved(event: MouseEvent) {
            moves++
        }

        override fun onMousePressed(event: MouseEvent) {
            if (!isMouseOver(event.x, event.y)) return
            isPointerDown = true
            onPress()
            event.consume()
        }

        override fun onMouseReleased(event: MouseEvent) {
            releases++
            super.onMouseReleased(event)
        }
    }

    private class Choices(count: Int, height: Float) {
        val rows = List(count) { Row() }
        val list = LinearLayoutWidget().apply {
            boundedRowHeight = 16f
            targetedMouseMove = true
            rows.forEachIndexed { index, row -> addChild("option$index", row) }
        }
        val panel = ScrollPanelWidget().apply {
            setContent(list)
            layoutIfDirty(80f, height)
        }

        fun scroll(y: Float) {
            panel.setScrollTarget(y)
            panel.scrollTo(0f, y)
        }

        fun draw(y: Float): Canvas {
            scroll(y)
            return Canvas().also(panel::render)
        }
    }

    @Test
    fun `aligned dropdown edges use the current offset and shortened lists clamp before drawing`() {
        val choices = Choices(1000, 62f)
        val panel = choices.panel
        assertEquals(4, choices.draw(2f).commands.size)
        panel.setScrollTarget(500f)
        assertEquals(4, Canvas().also(panel::render).commands.size)
        assertEquals(5, choices.draw(3f).commands.size)
        assertEquals(5, choices.rows.sumOf { it.recordings })
        assertTrue(choices.list.dirtyChildren.isEmpty())
        val fractional = Canvas(viewport = RenderViewport(100, 100, 80f, 80f))
        choices.scroll(2f)
        panel.render(fractional)
        assertEquals(5, fractional.commands.size)
        assertEquals(1000, Canvas(RenderMode.REFERENCE).also(panel::render).commands.size)
        choices.scroll(panel.maxScroll)
        for (index in 6..999) choices.list.removeChild("option$index")
        panel.layoutIfDirty(80f, 62f)
        assertEquals(34f, panel.scrollY)
        assertEquals(4, Canvas().also(panel::render).commands.size)
    }

    @Test
    fun `dropdown thumb keeps its drag outside the list but ignores it after release`() = FrameReplay().use { driver ->
        val panel = Choices(13, 62f).panel.apply { lp { size(80f, 62f) } }
        val bar = ScrollBarWidget(panel, Orientation.VERTICAL).apply {
            lp {
                size(5f, 62f)
                marginLeft(80f)
            }
        }
        val root = driver.a
        root.addChild("list", panel)
        root.addChild("bar", bar)
        root.layoutIfDirty(85f, 62f)
        UiClock.at(0L) { UiFrame.onFrame() }
        val press = MouseEvent.createPressEvent(82.0, 8.0, MOUSE_BUTTON_LEFT)
        root.dispatchEvent(press)
        assertTrue(press.isConsumed)
        root.dispatchEvent(MouseEvent.createDragEvent(92.0, 80.0, MOUSE_BUTTON_LEFT, 10.0, 72.0))
        root.dispatchEvent(MouseEvent.createReleaseEvent(92.0, 80.0, MOUSE_BUTTON_LEFT))
        root.dispatchEvent(MouseEvent.createDragEvent(82.0, 0.0, MOUSE_BUTTON_LEFT, -10.0, -80.0))
        UiClock.at(2_000_000_000L) { UiFrame.onFrame() }
        assertEquals(146f, panel.scrollY)
        assertEquals(0, UiFrame.callbackCount)
    }

    @Test
    fun `only changed rows record and the root evicts old drawings without changing a published frame`() {
        val choices = Choices(32, 32f)
        val rows = choices.rows
        val budget = choices.panel.rowCacheBudget
        rows[0].isSelected = true
        val first = choices.draw(0f)
        val bytes = first.quads()
        assertTrue(budget.retainedBytes > 0)
        budget.limitBytes = budget.retainedBytes * 3 / 2
        rows[1].background = ColorDrawable(0xff00ff00.toInt())
        rows[20].background = ColorDrawable(0xffff0000.toInt())
        rows[20].background = ColorDrawable(0xff0000ff.toInt())
        choices.draw(0f)
        assertEquals(listOf(1, 2, 0), listOf(rows[0], rows[1], rows[20]).map { it.recordings })
        choices.draw(16f)
        choices.draw(32f)
        assertEquals(1L, budget.evictions)
        choices.draw(16f)
        assertEquals(2, rows[1].recordings)
        val changed = choices.draw(320f).quads().first()
        assertEquals(1, rows[20].recordings)
        assertEquals(listOf(0, 0, 255), (12..14).map { changed[it].toInt() and 255 })
        choices.draw(choices.panel.maxScroll)
        val returned = choices.draw(0f)
        assertEquals(2, rows[0].recordings)
        assertTrue(rows[0].isSelected)
        assertTrue(budget.peakBytes <= budget.limitBytes)
        assertArrayEquals(bytes[0], returned.quads()[0])
        assertArrayEquals(bytes[1], first.quads()[1])
        choices.list.clearChildren()
        assertEquals(0L, budget.retainedBytes)
    }

    @Test
    fun `nested labels keep their drawing while hover moves and captured release survives leaving the panel`() {
        FrameReplay().use {
            val choices = Choices(100, 75f)
            val rows = choices.rows
            val panel = choices.panel
            for (row in rows) {
                row.background = StateListDrawable().apply {
                    setDefault(ColorDrawable(0x28ffffff))
                    addState(Widget.HOVERED, ColorDrawable(0x50ffffff))
                }
                row.addChild("label", TextWidget(row.name).apply { lp { matchParent(); marginHorizontal(3f) } })
            }
            panel.layoutIfDirty(80f, 75f)
            fun move(x: Double) = panel.dispatchEvent(MouseEvent.createMoveEvent(x, 4.0))
            fun label(canvas: Canvas, index: Int) = canvas.commands.map { it.command }
                .filterIsInstance<TextBlobRecord>().single { it.text == "option$index" }

            val first = choices.draw(0f)
            move(6.0)
            assertSame(rows[0].children["label"], panel.hoveredWidget)
            assertTrue(rows[0].isHovered)
            val hovered = choices.draw(0f)
            assertSame(label(first, 0), label(hovered, 0))
            assertNotSame(first.commands.first().command, hovered.commands.first().command)
            choices.scroll(16f)
            assertFalse(rows[0].isHovered)
            assertTrue(rows[1].isHovered)
            assertEquals(2, rows.sumOf { it.moves })
            move(90.0)
            choices.scroll(32f)
            assertFalse(rows.any { it.isHovered })
            move(6.0)
            panel.dispatchEvent(MouseEvent.createPressEvent(6.0, 4.0, 0))
            assertTrue(rows[2].isPressed)
            move(90.0)
            choices.scroll(320f)
            panel.dispatchEvent(MouseEvent.createReleaseEvent(90.0, 4.0, 0))
            assertEquals(1, rows[2].releases)
            assertEquals(1, rows.sumOf { it.releases })
            assertFalse(rows[2].isPressed)
            assertTrue(rows[2].isFocused)
        }
    }

    @Test
    fun `a changed placement falls back and replacement during press drops the old capture`() {
        val choices = Choices(32, 32f)
        val panel = choices.panel
        val moved = choices.rows.last()
        panel.rowCacheBudget.limitBytes = 1024L
        moved.translationY = -moved.y
        assertEquals(32, choices.draw(0f).commands.size)
        assertTrue(panel.rowCacheBudget.evictions > 0L)
        assertTrue(panel.rowCacheBudget.retainedBytes <= 1024L)
        panel.dispatchEvent(MouseEvent.createMoveEvent(4.0, 4.0))
        assertSame(moved, panel.hoveredWidget)
        moved.translationY = 0f
        choices.list.requestLayout()
        panel.layoutIfDirty(80f, 32f)
        val replacement = Row()
        choices.rows.first().onPress = { choices.list.replaceChild("option0", replacement) }
        panel.dispatchEvent(MouseEvent.createPressEvent(4.0, 4.0, 0))
        panel.layoutIfDirty(80f, 32f)
        panel.dispatchEvent(MouseEvent.createReleaseEvent(4.0, 4.0, 0))
        assertNull(choices.rows.first().parent)
        assertFalse(replacement.isFocused)
        assertEquals(0, replacement.releases)
        assertEquals(2, choices.draw(0f).commands.size)
        assertEquals(1, replacement.recordings)
    }
}
