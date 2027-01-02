package org.academy.api.client.gui.widget

import kotlin.random.Random
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.text.shape.ShapingCache
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class IncrementalLayoutTest {
    private class Probe : AbstractWidget() {
        var measures = 0
        var placements = 0
        var duringMeasure: (() -> Unit)? = null

        override fun measure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
            measures++
            super.measure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            duringMeasure?.invoke()
        }

        override fun layout(left: Float, top: Float, right: Float, bottom: Float) {
            placements++
            super.layout(left, top, right, bottom)
        }
    }

    private fun WidgetContainer.place(w: Float = 240f, h: Float = 120f) {
        measure(MeasureSpec(MeasureSpec.Mode.EXACTLY, w), MeasureSpec(MeasureSpec.Mode.EXACTLY, h))
        layout(0f, 0f, w, h)
    }

    @Test
    fun `independent children are measured and placed in tree order only once`() {
        for (root in listOf(FrameLayoutWidget(), AnchorLayoutWidget())) {
            val cells = List(1000) { index ->
                Probe().apply {
                    lp { size(10f, 12f); gravity(Gravity.RIGHT); anchors(1f, 0f) }
                    root.addChild("cell$index", this)
                }
            }
            root.place()
            val calls = mutableListOf<Int>()
            cells.forEachIndexed { i, cell -> cell.onLayoutComplete = { calls.add(i) } }
            cells[900].width = 31f
            cells[100].width = 27f
            cells[100].height = 20f
            cells[400].invalidate()
            root.place()
            assertEquals(listOf(100, 900), calls)
            assertEquals(213f, cells[100].x)
            assertEquals(209f, cells[900].x)
            assertEquals(1002, cells.sumOf { it.measures })
            assertEquals(1002, cells.sumOf { it.placements })
            assertFalse(root.isLayoutDirty)
        }
    }

    @Test
    fun `fixed rows isolate descendant changes even with distributed space`() {
        for (axis in Orientation.entries) {
            val list = LinearLayoutWidget().apply { orientation = axis }
            val cells = List(100) { i ->
                val cell = Probe().apply { lp { size(2f, 2f) } }
                list.addChild("row$i", FrameLayoutWidget().apply {
                    lp { size(1f, 1f); weight(1f) }
                    addChild("cell", cell)
                })
                cell
            }
            list.place()
            val before = cells.sumOf { it.measures }
            cells[41].width = 4f
            list.place()
            assertEquals(4f, cells[41].width)
            assertEquals(before + 1, cells.sumOf { it.measures })
            assertEquals(101, cells.sumOf { it.placements })
            list.children.getValue("row41").lp { weight(3f) }
            list.place()
            val row = list.children.getValue("row41")
            val other = list.children.getValue("row42")
            assertTrue(if (axis == Orientation.VERTICAL) row.height > other.height else row.width > other.width)
        }
    }

    @Test
    fun `wrap content still pushes siblings and updates scroll range`() {
        val cell = Probe().apply { lp { size(10f, 12f) } }
        val row = FrameLayoutWidget().apply {
            lp { width(80f); heightMode(SizeMode.WRAP_CONTENT) }
            addChild("cell", cell)
        }
        val next = Probe().apply { lp { size(80f, 10f) } }
        val list = LinearLayoutWidget().apply {
            addChild("row", row)
            addChild("next", next)
        }
        val panel = ScrollPanelWidget().apply { setContent(list); place(80f, 20f) }
        cell.height = 30f
        panel.place(80f, 20f)
        assertEquals(30f, next.y)
        assertEquals(20f, panel.maxScroll)
        panel.scrollTo(0f, 20f)
        cell.height = 5f
        panel.place(80f, 20f)
        assertEquals(5f, next.y)
        assertEquals(0f, panel.scrollY)
    }

    @Test
    fun `full invalidations supersede partial work and removed nodes stay detached`() {
        val root = FrameLayoutWidget()
        val a = Probe().apply { lp { size(10f, 10f) } }
        val b = Probe()
        root.addChild("a", a)
        root.addChild("b", b)
        root.place()
        a.width = 30f
        root.place(260f)
        assertEquals(260f, b.width)
        a.width = 40f
        root.lp { padding(10f) }
        root.place(260f)
        assertEquals(240f, b.width)
        a.width = 50f
        val before = b.measures
        ShapingCache.clear()
        root.place(260f)
        assertEquals(before + 1, b.measures)
        a.width = 60f
        root.removeChild("a")
        root.place(260f)
        assertEquals(50f, a.width)
        assertFalse(root.isLayoutDirty)
    }

    @Test
    fun `requests during partial measurement and placement survive until the next pass`() {
        val root = FrameLayoutWidget()
        val first = Probe()
        val second = Probe()
        val third = Probe()
        root.addChild("first", first)
        root.addChild("second", second)
        root.addChild("third", third)
        root.place()
        first.duringMeasure = { second.width = 42f }
        first.postLayout { third.height = 17f }
        first.width = 15f
        root.place()
        assertTrue(root.isLayoutDirty)
        root.place()
        assertEquals(42f, second.width)
        assertEquals(17f, third.height)
        assertFalse(root.isLayoutDirty)
    }

    @Test
    fun `filled grid uses final constraints once and tracks visible cell indices`() {
        val grid = GridLayoutWidget().apply { columns = 4 }
        val cells = List(17) { i -> Probe().also { grid.addChild("cell$i", it) } }
        cells[3].visibility = Widget.Visibility.GONE
        grid.place()
        assertEquals(16, cells.sumOf { it.measures })
        cells[10].lp { marginLeft(3f) }
        grid.place()
        assertEquals(17, cells.sumOf { it.measures })
        assertEquals(17, cells.sumOf { it.placements })
        assertEquals(63f to 60f, cells[10].x to cells[10].y)
        cells[10].lp { marginTop(5f) }
        cells[3].visibility = Widget.Visibility.VISIBLE
        grid.place()
        assertEquals(123f to 53f, cells[10].x to cells[10].y)
        assertEquals(24f, cells[3].height)
    }

    @Test
    fun `reparenting between measure and layout drops stale placements`() {
        val root = FrameLayoutWidget()
        val child = Probe()
        root.addChild("old", child)
        root.place()
        child.width = 80f
        root.measure(MeasureSpec(MeasureSpec.Mode.EXACTLY, 240f), MeasureSpec(MeasureSpec.Mode.EXACTLY, 120f))
        val newRoot = AnchorLayoutWidget()
        newRoot.addChild("new", child)
        newRoot.place(100f, 50f)
        root.layout(0f, 0f, 240f, 120f)
        assertEquals(2, child.placements)
        assertEquals(80f to 50f, child.width to child.height)
        assertTrue(root.isLayoutDirty)
    }

    @Test
    fun `unconstrained container restores descendants after measuring a different size`() {
        val root = FrameLayoutWidget()
        val child = Probe().apply { lp { matchParent(); padding(4f) } }
        root.addChild("child", child)
        val spec = MeasureSpec(MeasureSpec.Mode.UNSPECIFIED, 0f)
        root.measure(spec, spec)
        root.layout(0f, 0f, root.measuredWidth, root.measuredHeight)
        root.place()
        root.measure(spec, spec)
        root.layout(0f, 0f, root.measuredWidth, root.measuredHeight)
        assertEquals(8f to 8f, child.width to child.height)
    }

    @Test
    fun `mixed edits agree with forced layout at every frame`() {
        fun tree(): FrameLayoutWidget {
            val root = FrameLayoutWidget()
            for (i in 0 until 4) {
                val group = when (i) {
                    0 -> FrameLayoutWidget()
                    1 -> AnchorLayoutWidget()
                    2 -> GridLayoutWidget().apply { columns = 3; horizontalSpacing = 2f }
                    else -> LinearLayoutWidget().apply { spacing = 1f }
                }
                root.addChild("group$i", group)
                repeat(12) { j ->
                    val row = FrameLayoutWidget().apply {
                        lp { widthPercent(70f); height(4f); weight(1f) }
                        addChild("cell", Probe().apply { lp { size(5f, 2f); gravity(Gravity.CENTER) } })
                    }
                    group.addChild("row$j", row)
                }
            }
            return root
        }

        fun Widget.forceTree() {
            if (this is WidgetContainer) children.values.forEach { it.forceTree() }
            requestLayout()
        }

        fun compare(a: Widget, b: Widget, path: String) {
            assertEquals(
                listOf(a.x, a.y, a.width, a.height, a.measuredWidth, a.measuredHeight),
                listOf(b.x, b.y, b.width, b.height, b.measuredWidth, b.measuredHeight), path
            )
            if (a is WidgetContainer && b is WidgetContainer) {
                for ((key, child) in a.children) compare(child, b.children.getValue(key), "$path/$key")
            }
        }

        val actual = tree()
        val reference = tree()
        val random = Random(371)
        repeat(160) { frame ->
            repeat(random.nextInt(1, 6)) {
                val groupKey = "group${random.nextInt(4)}"
                val rowKey = "row${random.nextInt(12)}"
                val action = random.nextInt(8)
                val value = random.nextInt(1, 12).toFloat()
                for (root in listOf(actual, reference)) {
                    val group = root.children.getValue(groupKey) as WidgetContainer
                    val row = group.children.getValue(rowKey) as FrameLayoutWidget
                    val cell = row.children.getValue("cell")
                    when (action) {
                        0 -> row.visibility = if (row.isVisible()) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
                        1 -> row.lp { marginLeft(value); weight(value) }
                        2 -> row.lp { height(value); anchors(value / 12f, 0.5f) }
                        3 -> group.lp { padding(value) }
                        4 -> cell.height = value
                        else -> cell.width = value
                    }
                }
            }
            val w = 240f + frame / 17 * 3.5f
            reference.forceTree()
            reference.place(w)
            actual.place(w)
            compare(reference, actual, "frame $frame")
            assertFalse(actual.isLayoutDirty)
        }
    }
}
