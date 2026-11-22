package org.academy.internal.client.gui.layout

import org.academy.api.client.gui.dsl.blendQuad
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.margin
import org.academy.api.client.gui.dsl.marginLeft
import org.academy.api.client.gui.dsl.marginTop
import org.academy.api.client.gui.dsl.matchHeight
import org.academy.api.client.gui.dsl.matchWidth
import org.academy.api.client.gui.dsl.size
import org.academy.api.client.gui.widget.FrameLayoutWidget

internal class ReflectionFilterLayout(
    val root: FrameLayoutWidget,
    val panel: Rect,
    val title: Rect,
    val defaultMode: Rect,
    val modes: List<Rect>,
    val modeDescription: Rect,
    val forcedMovement: Rect,
    val librarySection: Rect,
    val libraryTitle: Rect,
    val search: Rect,
    val effects: ListBounds,
    val addButtons: List<Rect>,
    val rulesSection: Rect,
    val rulesTitle: Rect,
    val ruleTabs: List<Rect>,
    val rulePanes: List<RulePane>
) {
    val narrow: Boolean get() = ruleTabs.isNotEmpty()

    data class Rect(val x: Int, val y: Int, val width: Int, val height: Int) {
        val right: Int get() = x + width
        val bottom: Int get() = y + height
        val hasArea: Boolean get() = width > 0 && height > 0

        fun contains(x: Double, y: Double): Boolean =
            x >= this.x && x < right && y >= this.y && y < bottom
    }

    class ListBounds(val viewport: Rect) {
        val scrollbar = Rect(viewport.right - minOf(3, viewport.width), viewport.y, minOf(3, viewport.width), viewport.height)
        private val rowWidth = (viewport.width - 5).coerceAtLeast(0)
        private val fullRows = (viewport.height + ROW_GAP) / ROW_STRIDE

        fun row(index: Int): Rect? {
            val y = viewport.y + index * ROW_STRIDE
            if (index < 0 || y >= viewport.bottom || rowWidth == 0) return null
            return Rect(viewport.x, y, rowWidth, minOf(ROW_HEIGHT, viewport.bottom - y))
        }

        fun rowAt(x: Double, y: Double): Int? {
            if (!viewport.contains(x, y)) return null
            val index = ((y - viewport.y) / ROW_STRIDE).toInt()
            return index.takeIf { row(it)?.contains(x, y) == true }
        }

        fun maxScroll(size: Int): Int = (size - maxOf(1, fullRows)).coerceAtLeast(0)
    }

    data class RulePane(val heading: Rect, val list: ListBounds, val count: Rect, val remove: Rect)
}

internal fun buildReflectionFilterLayout(width: Int, height: Int): ReflectionFilterLayout {
    val margin = minOf(6, width / 16, height / 16)
    val panelW = minOf(520, width - margin * 2)
    val panelH = minOf(260, height - margin * 2)
    val panel = Rect((width - panelW) / 2, (height - panelH) / 2, panelW, panelH)
    val narrow = panelW < 424
    val short = panelH < 210
    val inset = minOf(10, panelW / 8)
    val innerX = panel.x + inset
    val innerW = panelW - inset * 2
    val gap = minOf(8, innerW / 8)
    val contentTop = if (short) 93 else 113
    val footerTop = maxOf(contentTop + 37, panelH - 24)
    val listTop = contentTop + 38

    fun bounds(x: Int, top: Int, w: Int, h: Int): Rect {
        val y = panel.y + minOf(top, panelH)
        return Rect(x, y, w, minOf(h.coerceAtLeast(0), panel.bottom - y))
    }

    val title = bounds(innerX, if (short) 6 else 8, (innerW - if (width >= 350) 104 else 20).coerceAtLeast(0), 10)
    val dividerY = if (short) 19 else 23
    val libraryW = minOf(170, (innerW - gap) * 2 / 5)
    val ruleX = innerX + libraryW + gap
    val ruleW = innerW - libraryW - gap
    val rules = bounds(ruleX, contentTop, ruleW, panelH - contentTop - 5)
    val library = bounds(innerX, contentTop, libraryW, panelH - contentTop - 5)
    val ruleInset = minOf(4, ruleW / 8)
    val libraryInset = minOf(4, libraryW / 8)
    val paneRow = bounds(ruleX + ruleInset, contentTop + 17, ruleW - ruleInset * 2, 17)
    val panes = if (narrow) listOf(paneRow) else paneRow.columns(2, 6)
    val libraryContentX = innerX + libraryInset
    val libraryContentW = libraryW - libraryInset * 2

    val root = FrameLayoutWidget().apply { layoutParams = FrameLayoutWidget.LayoutParams() }
    val surface = FrameLayoutWidget()
    root.addChild("panel", surface)
    surface.lp {
        size(panelW.toFloat(), panelH.toFloat())
        margin(panel.x.toFloat(), panel.y.toFloat(), 0f, 0f)
    }
    if (panelW > 8 && panelH > 8) {
        surface.blendQuad("panel_background") {
            matchWidth()
            matchHeight()
            alpha = 0.5f
            marginLeft = 4f
            marginTop = 4f
            marginRight = 4f
            marginBottom = 4f
            drawLine = true
            red = 0f
            green = 0f
            blue = 0f
        }
        surface.fill(BORDER, "border_left") {
            size(1f, (panelH - 8).toFloat())
            marginTop(4f)
        }
        surface.fill(BORDER, "border_right") {
            size(1f, (panelH - 8).toFloat())
            marginLeft((panelW - 1).toFloat())
            marginTop(4f)
        }
    }
    if (panelW > 14 && panelH > dividerY) {
        surface.fill(BORDER, "title_divider") {
            size((panelW - 14).toFloat(), 1f)
            margin(7f, dividerY.toFloat(), 7f, 0f)
        }
    }

    return ReflectionFilterLayout(
        root = root,
        panel = panel,
        title = title,
        defaultMode = bounds(innerX, if (short) 24 else 30, innerW, 10),
        modes = bounds(innerX, if (short) 35 else 42, innerW, if (short) 16 else 18).columns(3, 4),
        modeDescription = bounds(innerX, if (short) 53 else 65, innerW, 20),
        forcedMovement = bounds(innerX, if (short) 74 else 88, minOf(innerW, 244), if (short) 16 else 18),
        librarySection = library,
        libraryTitle = bounds(libraryContentX, contentTop + 4, libraryContentW, 10),
        search = bounds(libraryContentX, contentTop + 17, libraryContentW, 17),
        effects = ListBounds(bounds(libraryContentX, listTop, libraryContentW, footerTop - listTop - 3)),
        addButtons = bounds(libraryContentX, footerTop, libraryContentW, 17).columns(2, 4),
        rulesSection = rules,
        rulesTitle = bounds(ruleX + ruleInset, contentTop + 4, ruleW - ruleInset * 2, 10),
        ruleTabs = if (narrow) paneRow.columns(2, 4) else emptyList(),
        rulePanes = panes.map { pane ->
            val removeWidth = minOf(62, pane.width * 2 / 3)
            RulePane(
                heading = pane,
                list = ListBounds(bounds(pane.x, listTop, pane.width, footerTop - listTop - 3)),
                count = bounds(pane.x, footerTop, (pane.width - removeWidth - 3).coerceAtLeast(0), 17),
                remove = bounds(pane.right - removeWidth, footerTop, removeWidth, 17)
            )
        }
    )
}

private fun Rect.columns(count: Int, preferredGap: Int): List<Rect> {
    val gap = minOf(preferredGap, width / count)
    val cellsWidth = width - gap * (count - 1)
    return List(count) { index ->
        val start = cellsWidth * index / count
        val end = cellsWidth * (index + 1) / count
        Rect(x + start + gap * index, y, end - start, height)
    }
}

private typealias Rect = ReflectionFilterLayout.Rect
private typealias ListBounds = ReflectionFilterLayout.ListBounds
private typealias RulePane = ReflectionFilterLayout.RulePane

private const val BORDER = 0x60FFFFFF
private const val ROW_HEIGHT = 20
private const val ROW_GAP = 3
private const val ROW_STRIDE = ROW_HEIGHT + ROW_GAP
