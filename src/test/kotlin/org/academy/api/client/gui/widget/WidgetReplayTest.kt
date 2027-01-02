package org.academy.api.client.gui.widget

import org.academy.api.client.gui.event.ScrollEvent
import org.academy.AcademyCraft
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.weight
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiClock
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.layoutIfDirty
import org.academy.api.client.gui.render.quads
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.model.Ellipsize
import org.academy.api.client.gui.text.record.TextBlobRecord
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class WidgetReplayTest {
    @Test
    fun `R8 child post layout request survives parent finishing`() {
        val root = FrameLayoutWidget()
        val child = FillWidget(-1).apply { lp { size(10f, 10f) } }
        var calls = 0
        child.postLayout { calls++; child.width = 20f }
        root.addChild("row", child)
        repeat(3) { root.layoutIfDirty(100f, 100f) }
        assertEquals(20f, child.width)
        assertEquals(1, calls)
        assertFalse(root.isLayoutDirty)
    }

    @Test
    fun `R8b runtime weight requests one new layout only when changed`() {
        val row = LinearLayoutWidget().apply { orientation = Orientation.HORIZONTAL; spacing = 4f }
        val first = FillWidget(-1).apply { lp { size(0f, 20f); weight(1f) } }
        val second = FillWidget(-1).apply { lp { size(0f, 20f); weight(2f) } }
        row.addChild("first", first)
        row.addChild("second", second)
        row.layoutIfDirty(100f, 20f)
        assertEquals(32f to 64f, first.width to second.width)
        first.weight(2f)
        row.layoutIfDirty(100f, 20f)
        assertEquals(48f to 48f, first.width to second.width)
        first.weight(2f)
        assertFalse(row.isLayoutDirty)
        first.lp { marginLeft(2f); paddingRight(3f) }
        assertTrue(row.isLayoutDirty)
    }

    @Test
    fun `R13 rename move and replacement preserve ownership and order`() = FrameReplay().use { driver ->
        val x = FrameLayoutWidget()
        val y = FillWidget(0)
        val z = FillWidget(-1)
        driver.a.addChild("old", x)
        driver.a.addChild("new", y)
        driver.a.focusedChild = x
        x.name = "changed"
        driver.b.addChild("new", x)
        assertEquals(mapOf("new" to y), driver.a.children)
        assertSame(driver.b, x.parent)
        assertNull(driver.a.focusedChild)
        assertFalse(x.isFocused)
        driver.b.addChild("last", FrameLayoutWidget())
        driver.b.addChild("new", z)
        assertEquals(listOf("new", "last"), driver.b.children.keys.toList())
        assertFalse(x.isAttached())
        assertNull(x.parent)
        assertTrue(y.isAttached())
        val scroll = ScrollPanelWidget()
        scroll.addChild("one", x)
        assertThrows<IllegalStateException> { scroll.addChild("two", y) }
        assertSame(driver.a, y.parent)
        assertThrows<IllegalArgumentException> { x.addChild("cycle", scroll) }
        assertSame(scroll, x.parent)
    }

    @Test
    fun `R10 press uses inverse parent transform before first draw`() {
        fun progress(x: Double, y: Double, configure: FrameLayoutWidget.() -> Unit): Float {
            val bar = SeekBarWidget()
            val root = FrameLayoutWidget().apply {
                origin = 0f
                configure()
                addChild("bar", bar)
                layoutIfDirty(100f, 10f)
            }
            root.dispatchEvent(MouseEvent.createPressEvent(x, y, 0))
            return bar.progress
        }
        assertEquals(25f, progress(45.0, 5.0) { translationX = 20f })
        assertEquals(75f, progress(150.0, 5.0) { scaleX = 2f })
        assertEquals(0f, progress(25.0, 5.0) { scaleX = 0f })
        assertEquals(25f, progress(5.0, 25.0) { rotation = 90f; translationX = 10f }, 1e-4f)
    }

    @Test
    fun `R11 release outside a pager ends tracking exactly once`() {
        val pager = PagerLayoutWidget()
        val bar = SeekBarWidget()
        pager.addChild("bar", bar)
        pager.layoutIfDirty(100f, 10f)
        pager.dispatchEvent(MouseEvent.createPressEvent(25.0, 5.0, 0))
        val release = MouseEvent.createReleaseEvent(110.0, 5.0, 0)
        pager.dispatchEvent(release)
        pager.dispatchEvent(MouseEvent.createDragEvent(50.0, 5.0, 0, -60.0, 0.0))
        assertEquals(25f, bar.progress)
        assertTrue(release.isConsumed)
        val duplicate = MouseEvent.createReleaseEvent(110.0, 5.0, 0)
        pager.dispatchEvent(duplicate)
        assertFalse(duplicate.isConsumed)
    }

    @Test
    fun `hiding disabling or switching a page cancels the entire captured path`() {
        for (change in listOf("hide", "disable", "switch", "jump")) {
            val root = FrameLayoutWidget()
            val pager = PagerLayoutWidget()
            val releases = mutableListOf<String>()
            fun slider(label: String) = object : SeekBarWidget() {
                override fun onMouseReleased(event: MouseEvent) {
                    releases.add(label)
                    super.onMouseReleased(event)
                }
            }

            val first = slider("first")
            val second = slider("second")
            pager.addChild("first", first)
            pager.addChild("second", second)
            root.addChild("pages", pager)
            root.layoutIfDirty(100f, 20f)
            root.dispatchEvent(MouseEvent.createMoveEvent(25.0, 5.0))
            root.dispatchEvent(MouseEvent.createPressEvent(25.0, 5.0, 1))
            assertEquals(25f, first.progress)
            when (change) {
                "hide" -> {
                    first.visibility = Widget.Visibility.INVISIBLE
                    first.visibility = Widget.Visibility.VISIBLE
                }

                "disable" -> {
                    pager.isEnabled = false
                    pager.isEnabled = true
                }

                "switch" -> pager.switchToPage(1, false)
                "jump" -> pager.jumpToPage(1)
            }
            assertNull(root.hoveredWidget)
            assertFalse(first.isHovered)
            root.dispatchEvent(MouseEvent.createDragEvent(50.0, 5.0, 1, 25.0, 0.0))
            root.dispatchEvent(MouseEvent.createReleaseEvent(50.0, 5.0, 1))
            assertEquals(25f, first.progress)
            assertEquals(0f, second.progress)
            assertTrue(releases.isEmpty(), change)
            root.dispatchEvent(MouseEvent.createPressEvent(75.0, 5.0, 1))
            root.dispatchEvent(MouseEvent.createReleaseEvent(75.0, 5.0, 1))
            assertEquals(listOf(if (pager.currentPage == 0) "first" else "second"), releases)
        }
    }

    @Test
    fun `R5 local recording culls offscreen rows while R5b keeps full mouse traversal`() {
        var recordings = 0
        var moves = 0
        var visits = 0
        val renderedRows = mutableListOf<Int>()
        val list = LinearLayoutWidget().apply { boundedRowHeight = 16f }
        repeat(1000) { i ->
            list.addChild("$i", object : AbstractWidget() {
                init {
                    lp { size(16f, 16f) }
                }

                override fun isVisible(): Boolean {
                    visits++
                    return super.isVisible()
                }

                override fun onMouseMoved(event: MouseEvent) {
                    moves++
                }

                override fun drawLocal(context: Canvas) {
                    recordings++
                    renderedRows.add(i)
                    context.pose().translate(2f, 2f)
                    context.submit(FillRectDrawCommand(10f, 10f, 1f, 1f, 1f, 1f))
                }
            })
        }
        val panel = ScrollPanelWidget().apply { setContent(list); layoutIfDirty(16f, 160f) }
        panel.dispatchEvent(MouseEvent.createMoveEvent(4.0, 4.0))
        assertSame(list.children["0"], panel.hoveredWidget)
        panel.dispatchEvent(MouseEvent.createMoveEvent(20.0, 4.0))
        assertNull(panel.hoveredWidget)
        val scrolls = listOf(0f, 0f, 8f, 16f)
        val expectedRecordings = listOf(10, 0, 1, 0)
        val indices = scrolls.mapIndexed { index, scroll ->
            moves = 0
            recordings = 0
            renderedRows.clear()
            panel.setScrollTarget(scroll)
            panel.scrollTo(0f, scroll)
            visits = 0
            val canvas = Canvas().also(panel::render)
            assertTrue(visits <= 22)
            assertEquals(scroll, panel.scrollY)
            assertEquals(expectedRecordings[index], recordings, "index=$index scroll=$scroll rows=$renderedRows")
            canvas.quads().size * 6
        }
        assertEquals(listOf(60, 60, 66, 60), indices)
        moves = 0
        panel.dispatchEvent(MouseEvent.createMoveEvent(4.0, 4.0))
        assertEquals(1000, moves)
        assertSame(list.children["1"], panel.hoveredWidget)
    }

    @Test
    fun `R5c scrolling outside does not restore hover`() {
        val list = LinearLayoutWidget()
        repeat(20) { i -> list.addChild("$i", FillWidget(-1).apply { lp { size(16f, 16f) } }) }
        val panel = ScrollPanelWidget().apply { setContent(list); layoutIfDirty(16f, 160f) }
        fun move(x: Double) = panel.dispatchEvent(MouseEvent.createMoveEvent(x, 4.0))
        move(4.0)
        assertSame(list.children["0"], panel.hoveredWidget)
        move(20.0)
        assertNull(panel.hoveredWidget)
        panel.scrollTo(0f, 16f)
        assertNull(panel.hoveredWidget)
        assertFalse(list.children.getValue("1").isHovered)
        move(4.0)
        assertSame(list.children["1"], panel.hoveredWidget)
    }

    @Test
    fun `R5b targeted fixed rows only inspect the candidate row`() {
        var moves = 0
        var checks = 0
        val list = LinearLayoutWidget().apply { targetedMouseMove = true }
        repeat(1000) { i ->
            list.addChild("$i", object : AbstractWidget() {
                init {
                    lp { size(16f, 16f) }
                }

                override fun isMouseOver(mouseX: Double, mouseY: Double): Boolean {
                    checks++
                    return super.isMouseOver(mouseX, mouseY)
                }

                override fun onMouseMoved(event: MouseEvent) {
                    moves++
                }
            })
        }
        val panel = ScrollPanelWidget().apply { setContent(list); layoutIfDirty(16f, 160f) }
        panel.dispatchEvent(MouseEvent.createMoveEvent(4.0, 4.0))
        assertSame(list.children["0"], panel.hoveredWidget)
        assertEquals(1, moves)
        assertTrue(checks <= 6)

        checks = 0
        moves = 0
        panel.scrollTo(0f, 16f)
        assertSame(list.children["1"], panel.hoveredWidget)
        assertEquals(1, moves)
        assertTrue(checks <= 6)
    }

    @Test
    fun `padded scroll reaches the last margin and releases its frame callback`() = FrameReplay().use {
        val content = FillWidget(-1).apply {
            lp {
                size(60f, 120f)
                margin(1f, 2f, 3f, 4f)
            }
        }
        val panel = ScrollPanelWidget().apply {
            lp { padding(6f, 5f, 9f, 5f) }
            setContent(content)
            dispatchAttached()
        }
        try {
            panel.scrollToEnd()
            panel.layoutIfDirty(80f, 100f)
            assertEquals(36f, panel.maxScroll)
            assertEquals(1, UiFrame.callbackCount)
            UiClock.at(0L) { UiFrame.onFrame() }
            UiClock.at(500_000_000L) { UiFrame.onFrame() }
            assertTrue(panel.scrollY > 35f && panel.scrollY < 36f, panel.scrollY.toString())
            UiClock.at(2_000_000_000L) { UiFrame.onFrame() }
            assertEquals(panel.maxScroll, panel.scrollY)
            assertEquals(0, UiFrame.callbackCount)
            assertEquals(7f, content.getAbsoluteX())
            assertEquals(91f, content.getAbsoluteY() + content.height)
            assertTrue(content.isMouseOver(7.0, 90.5))
            assertFalse(content.isMouseOver(7.0, 91.0))
            panel.dispatchEvent(ScrollEvent(10.0, 20.0, -1.0))
            assertEquals(0, UiFrame.callbackCount)
            panel.setScrollTarget(0f)
            content.height = 20f
            panel.layoutIfDirty(80f, 100f)
            assertEquals(0f, panel.scrollY)
            assertEquals(0, UiFrame.callbackCount)
            assertEquals(7f, content.getAbsoluteY())
        } finally {
            panel.dispatchDetached()
        }
    }

    @Test
    fun `horizontal scroll and thumb share the same padded range after a wheel event`() = FrameReplay().use {
        val panel = ScrollPanelWidget(Orientation.HORIZONTAL).apply {
            lp { padding(4f, 0f, 6f, 0f) }
            setContent(FillWidget(-1).apply { lp { size(130f, 20f) } })
            layoutIfDirty(100f, 20f)
            dispatchAttached()
        }
        val bar = object : ScrollBarWidget(panel, Orientation.HORIZONTAL) {
            val end get() = thumbPosition + thumbSize
        }
        try {
            bar.layout(0f, 0f, 100f, 5f)
            UiClock.at(0L) { UiFrame.onFrame() }
            panel.dispatchEvent(ScrollEvent(10.0, 10.0, -4.0))
            UiClock.at(2_000_000_000L) { UiFrame.onFrame() }
            assertEquals(40f, panel.scrollX)
            assertEquals(0f, panel.scrollY)
            assertEquals(100f, bar.end, 0.001f)
            panel.setContent(null)
            panel.layoutIfDirty(100f, 20f)
            assertEquals(0f, panel.maxScroll)
            assertEquals(0f, panel.scrollX)
            assertEquals(0, UiFrame.callbackCount)
        } finally {
            panel.dispatchDetached()
        }
    }

    @Test
    fun `scroll animation advances once per frame instead of per render`() {
        UiFrame.clear()
        val panel = ScrollPanelWidget()
        panel.setContent(FillWidget(-1).apply {
            width = 100f
            height = 100f
        })
        panel.layoutIfDirty(20f, 20f)
        panel.dispatchAttached()
        try {
            UiClock.at(0L) { UiFrame.onFrame() }
            panel.setScrollTarget(30f)
            UiClock.at(100_000_000L) { UiFrame.onFrame() }
            val afterUpdate = panel.scrollY
            assertTrue(afterUpdate > 0f)
            panel.render(Canvas())
            panel.render(Canvas())
            assertEquals(afterUpdate, panel.scrollY)
        } finally {
            panel.dispatchDetached()
            UiFrame.clear()
        }
    }

    @Test
    fun `a finished marquee restarts once for another overflowing title`() = FrameReplay().use { driver ->
        val title = TextWidget("Academy City").apply {
            lp { size(14f, 20f) }
            ellipsize = Ellipsize.MARQUEE
            marqueeSpeed = 1000f
            marqueeRepeatLimit = 1
        }
        driver.a.addChild("title", title)
        driver.frame(0)
        driver.frame(1)
        driver.frame(1000)
        assertTrue(title.marquee.finished)
        assertEquals(0, UiFrame.callbackCount)
        title.text = "Academy Craft"
        driver.frame(1001)
        assertEquals(1, UiFrame.callbackCount)
        driver.frame(1002)
        driver.frame(1012)
        assertEquals(10f, title.marquee.scroll, 0.001f)
        repeat(2) { title.render(Canvas()) }
        assertEquals(10f, title.marquee.scroll, 0.001f)
        title.marqueeRepeatLimit = 0
        assertEquals(0, UiFrame.callbackCount)
    }

    @Test
    fun `caret changes preserve the text record and consume only the current blink phase`() =
        FrameReplay().use { driver ->
            val field = TextInputWidget(50).apply { text = "A" }
            driver.a.addChild("field", field)
            driver.frame(0, before = { driver.a.focusedChild = field })
            fun draw() = Canvas().also(driver.a::render).commands
            val first = draw()
            assertEquals(3, first.size)
            assertTrue(first[1].command is TextBlobRecord)
            driver.frame(499)
            assertSame(first.last().command, draw().last().command)
            driver.frame(500)
            val hidden = draw()
            assertEquals(2, hidden.size)
            assertSame(first[1].command, hidden[1].command)
            driver.frame(1000)
            assertEquals(3, draw().size)
            field.text = "B"
            assertEquals("B", (draw()[1].command as TextBlobRecord).text)
            assertEquals("A", (first[1].command as TextBlobRecord).text)
        }

    @Test
    fun `R14 publishing a glyph between roots preserves both marquees and clearing only stops the title`() =
        FrameReplay().use { driver ->
            val labels = driver.roots.map { root ->
                TextWidget("Academy City").apply {
                    lp { size(14f, 20f) }

                    ellipsize = Ellipsize.MARQUEE
                    marqueeFadeSize = 6f
                    gravity = Gravity.CENTER
                }.also { root.addChild("metadata", it) }
            }
            GlyphSignal.clear()
            try {
                driver.frame(0)
                driver.frame(1)
                driver.frame(101, between = { GlyphSignal.markReady(FontRepository.DEFAULT_FONT_ID, 5) })
                assertEquals(0L, GlyphSignal.version)
                labels.forEach { assertEquals(3f, it.marquee.scroll, 0.001f) }
                driver.frame(201)
                assertEquals(1L, GlyphSignal.version)
                assertEquals(2, UiFrame.callbackCount)
                labels.forEach { assertEquals(6f, it.marquee.scroll, 0.001f) }
                labels.first().text = ""
                assertEquals(listOf(0, 1), driver.frame(301))
                assertEquals(1, UiFrame.callbackCount)
                assertEquals(0f, labels.first().marquee.scroll)
                assertEquals(9f, labels.last().marquee.scroll, 0.001f)
            } finally {
                GlyphSignal.clear()
            }
        }

    @Test
    fun `R14 clearing one title stops only its marquee`() = FrameReplay().use { driver ->
        fun title() = TextWidget("Academy City").apply { ellipsize = Ellipsize.MARQUEE }
        val title = title()
        val author = title()
        driver.a.addChild("title", title)
        driver.b.addChild("author", author)
        val w = MeasureSpec(MeasureSpec.Mode.EXACTLY, 12f)
        val h = MeasureSpec(MeasureSpec.Mode.EXACTLY, 40f)
        title.measure(w, h)
        author.measure(w, h)
        assertEquals(2, UiFrame.callbackCount)
        title.text = ""
        title.measure(w, h)
        assertFalse(title.isMarqueeActive)
        assertTrue(author.isMarqueeActive)
        assertEquals(1, UiFrame.callbackCount)
    }

    @Test
    fun `R14 existing and new titles agree after changing fallback font`() = FrameReplay().use { driver ->
        val previous = FontRepository.searchOrder()
        val fallback = AcademyCraft.academy("fonts/wqy-microhei-modified.ttf")
        val width = MeasureSpec(MeasureSpec.Mode.UNSPECIFIED, 0f)
        val height = MeasureSpec(MeasureSpec.Mode.EXACTLY, 40f)
        fun title() = TextWidget("学院都市").apply { textSize = 12f }
        try {
            FontRepository.setFontSearchOrder(emptyList())
            val old = title()
            old.measure(width, height)
            val before = old.measuredWidth
            val scrolling = title().apply {
                lp { size(40f, 40f) }

                ellipsize = Ellipsize.MARQUEE
            }
            val centered = title().apply {
                lp { size(80f, 40f) }

                gravity = Gravity.CENTER
            }
            driver.a.addChild("title", FrameLayoutWidget().apply {
                lp { size(80f, 40f) }

                addChild("scrolling", scrolling)
            })
            driver.b.addChild("centered", centered)
            driver.frame(0)
            assertFalse(scrolling.isMarqueeActive)
            assertFalse(driver.a.isLayoutDirty)
            assertFalse(driver.b.isLayoutDirty)
            FontRepository.getFont(fallback)
            FontRepository.setFontSearchOrder(listOf(fallback))
            assertTrue(driver.a.isLayoutDirty)
            assertTrue(driver.b.isLayoutDirty)
            driver.frame(1)
            assertTrue(scrolling.isMarqueeActive)
            assertEquals(1, UiFrame.callbackCount)
            assertEquals(16f, Canvas().also(driver.b::render).commands.single().pose.pose().m30(), 0.01f)
            val fresh = title()
            fresh.measure(width, height)
            old.measure(width, height)
            assertNotEquals(before, fresh.measuredWidth)
            assertEquals(48f, fresh.measuredWidth, 0.01f)
            assertEquals(fresh.measuredWidth, old.measuredWidth)
            FontRepository.setFontSearchOrder(listOf(fallback))
            assertFalse(driver.a.isLayoutDirty)
            driver.frame(2)
            assertEquals(1, UiFrame.callbackCount)
        } finally {
            FontRepository.setFontSearchOrder(previous)
        }
    }

    @Test
    fun `a press rebuilding its own row does not give the replacement focus or release`() =
        FrameReplay().use { driver ->
            var releases = 0
            val replacement = object : AbstractWidget() {
                override fun onMouseReleased(event: MouseEvent) {
                    releases++
                }
            }
            val original = object : ButtonWidget() {
                override fun onMousePressed(event: MouseEvent) {
                    isPointerDown = true
                    driver.a.replaceChild("row", replacement)
                    event.consume()
                }
            }
            driver.a.addChild("row", original)
            driver.a.layoutIfDirty(100f, 20f)
            driver.a.dispatchEvent(MouseEvent.createMoveEvent(5.0, 5.0))
            driver.a.dispatchEvent(MouseEvent.createPressEvent(5.0, 5.0, 0))
            driver.a.layoutIfDirty(100f, 20f)
            driver.a.dispatchEvent(MouseEvent.createReleaseEvent(5.0, 5.0, 0))
            assertEquals(0, releases)
            assertNull(driver.a.focusedChild)
            assertFalse(original.isAttached())
            assertFalse(original.isHovered)
            driver.a.addChild("row", original)
            original.isHovered = true
            assertFalse(original.isPressed)
        }
}
