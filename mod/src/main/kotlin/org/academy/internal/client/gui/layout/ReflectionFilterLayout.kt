package org.academy.internal.client.gui.layout

internal data class ReflectionFilterLayout(
    val panel: Rect,
    val title: Rect,
    val headerRule: Rect,
    val footerRule: Rect,
    val done: Rect,
    val footerNote: Rect,
    val body: Body? = null
) {
    data class Rect(val x: Int, val y: Int, val width: Int, val height: Int) {
        val right: Int get() = x + width
        val bottom: Int get() = y + height
        val hasArea: Boolean get() = width > 0 && height > 0

        fun contains(x: Double, y: Double): Boolean =
            x >= this.x && x < right && y >= this.y && y < bottom

        fun insetX(inset: Int): Rect = copy(x = x + inset, width = width - inset * 2)

        fun columns(count: Int, gap: Int): List<Rect> {
            val available = width - gap * (count - 1)
            return List(count) { index ->
                val start = available * index / count
                val end = available * (index + 1) / count
                Rect(x + start + index * gap, y, end - start, height)
            }
        }
    }

    data class Body(
        val headerNote: Rect,
        val modes: List<Rect>,
        val modeDescription: Rect,
        val forcedMovement: Rect,
        val bodyRule: Rect,
        val splitRule: Rect,
        val libraryTabs: List<Rect>,
        val search: Rect,
        val tagRefresh: Rect,
        val tagPanes: List<TagPane>,
        val effects: ListBounds,
        val addButtons: List<Rect>,
        val fieldAddButtons: List<Rect>,
        val ruleTabs: List<Rect>,
        val rulePanes: List<RulePane>
    ) {
        val narrow: Boolean get() = ruleTabs.isNotEmpty()
    }

    class ListBounds(val viewport: Rect) {
        val scrollbar = Rect(viewport.right - 2, viewport.y, 2, viewport.height)
        val visibleRows: Int = (viewport.height + ROW_GAP) / ROW_STRIDE

        fun row(index: Int): Rect? = if (index in 0 until visibleRows) {
            Rect(viewport.x, viewport.y + index * ROW_STRIDE, viewport.width - 4, ROW_HEIGHT)
        } else null

        fun rowAt(x: Double, y: Double): Int? {
            if (!viewport.contains(x, y)) return null
            val index = ((y - viewport.y) / ROW_STRIDE).toInt()
            return index.takeIf { row(it)?.contains(x, y) == true }
        }

        fun maxScroll(size: Int): Int = (size - visibleRows).coerceAtLeast(0)
    }

    data class RulePane(val heading: Rect, val policy: Rect, val list: ListBounds, val remove: Rect)
    data class TagPane(val heading: Rect, val list: ListBounds, val action: Rect)
}

internal fun buildReflectionFilterLayout(width: Int, height: Int, guideWidth: Int): ReflectionFilterLayout {
    val margin = (width / 32).coerceIn(6, 20)
    val panelWidth = (width - margin * 2).coerceIn(0, 600)
    val panelHeight = (height - 12).coerceIn(0, (panelWidth * 53 / 100).coerceIn(206, 260))
    val panel = Rect((width - panelWidth) / 2, (height - panelHeight) / 2, panelWidth, panelHeight)
    val headerRule = panel.copy(y = panel.y + 22, height = 1)
    val footerRule = panel.copy(y = panel.bottom - 28, height = 1)
    val inset = minOf(6, panelWidth / 2)
    val inner = panel.insetX(inset)
    val doneWidth = minOf(58, inner.width)
    val done = Rect(inner.right - doneWidth, footerRule.y + 4, doneWidth, 20)
    val title = inner.copy(y = panel.y + 6, height = 10)
    val footer = Rect(inner.x, done.y, (done.x - inner.x - 6).coerceAtLeast(0), done.height)
    if (panelWidth < 232 || panelHeight < 184) return ReflectionFilterLayout(
        panel,
        title,
        headerRule,
        footerRule,
        done,
        footer
    )

    val narrow = panelWidth < 390
    val bodyRule = panel.copy(y = panel.y + 77, height = 1)
    val railWidth = maxOf(if (narrow) 106 else 132, panelWidth * 31 / 100)
    val split = Rect(panel.right - railWidth - 1, bodyRule.bottom, 1, footerRule.y - bodyRule.bottom)
    val library = Rect(inner.x, bodyRule.bottom, split.x - inset - inner.x, split.height)
    val rail = Rect(split.right + inset, library.y, inner.right - split.right - inset, split.height)
    val headings = rail.copy(y = rail.y + 4, height = 16)
    val listTop = bodyRule.y + 37
    val actionsY = footerRule.y - 19
    val listHeight = actionsY - listTop - 3
    val tagHeading = if (listHeight >= ROW_HEIGHT + 14) 14 else 0
    val panes = if (narrow) listOf(headings) else headings.columns(2, 6)
    val noteRight = panel.right - guideWidth
    val noteWidth = minOf(152, (noteRight - title.x - 96).coerceAtLeast(0))
    return ReflectionFilterLayout(
        panel, title.copy(width = noteRight - noteWidth - title.x - 4), headerRule, footerRule, done, footer,
        ReflectionFilterLayout.Body(
            headerNote = Rect(noteRight - noteWidth, title.y, noteWidth, title.height),
            modes = Rect(inner.x, panel.y + 27, minOf(198, inner.width), 16).columns(3, 4),
            modeDescription = inner.copy(y = panel.y + 45, height = 18),
            forcedMovement = Rect(inner.x, panel.y + 63, minOf(230, inner.width), 12),
            bodyRule = bodyRule,
            splitRule = split,
            libraryTabs = library.copy(y = library.y + 3, height = 13).columns(3, 4),
            search = library.copy(y = library.y + 18, height = 16),
            tagRefresh = Rect(rail.right - 68, library.y + 18, 68, 16),
            tagPanes = inner.columns(2, 8).map { pane ->
                val buttonWidth = if (tagHeading == 0) 48 else 68
                ReflectionFilterLayout.TagPane(
                    heading = if (tagHeading == 0) Rect(pane.x, actionsY, pane.width - buttonWidth - 4, 16)
                    else pane.copy(y = listTop, height = tagHeading),
                    list = ListBounds(pane.copy(y = listTop + tagHeading, height = listHeight - tagHeading)),
                    action = Rect(pane.right - buttonWidth, actionsY, buttonWidth, 16)
                )
            },
            effects = ListBounds(library.copy(y = listTop, height = listHeight)),
            addButtons = library.copy(y = actionsY, width = minOf(184, library.width), height = 16).columns(2, 4),
            fieldAddButtons = library.copy(y = actionsY, width = minOf(240, library.width), height = 16).columns(3, 4),
            ruleTabs = if (narrow) headings.columns(2, 4) else emptyList(),
            rulePanes = panes.map { pane ->
                val removeWidth = minOf(44, pane.width * 2 / 3)
                RulePane(
                    heading = pane,
                    policy = pane.copy(y = bodyRule.y + 23, height = 12),
                    list = ListBounds(pane.copy(y = listTop, height = listHeight)),
                    remove = Rect(pane.right - removeWidth, actionsY, removeWidth, 16)
                )
            }
        )
    )
}

private typealias Rect = ReflectionFilterLayout.Rect
private typealias ListBounds = ReflectionFilterLayout.ListBounds
private typealias RulePane = ReflectionFilterLayout.RulePane

private const val ROW_HEIGHT = 18
private const val ROW_GAP = 3
private const val ROW_STRIDE = ROW_HEIGHT + ROW_GAP
