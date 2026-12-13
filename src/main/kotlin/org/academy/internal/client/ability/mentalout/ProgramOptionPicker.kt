package org.academy.internal.client.ability.mentalout

import com.google.gson.JsonElement
import org.academy.internal.client.ability.program.ProgramConfigurationOptions.Option
import org.academy.internal.client.gui.layout.ProgramEditorBounds
import kotlin.math.ceil

internal class ProgramOptionPicker(
    options: List<Option>,
    current: JsonElement,
    anchor: ProgramEditorBounds,
    panel: ProgramEditorBounds,
    measure: (String) -> Float
) {
    data class Choice(val option: Option, val label: String, val current: Boolean)

    private val choices = options.map { Choice(it, it.label().string, it.value() == current) }
    private val rowLimit: Int
    private val openUp: Boolean
    val visibleRows: Int get() = matches.size.coerceIn(1, rowLimit)
    val searchY: Int get() = if (openUp) bounds.height - HEADER + GAP else GAP
    var bounds: ProgramEditorBounds
        private set
    var list: ProgramEditorBounds
        private set
    var matches = choices
        private set
    var cursor = 0
        private set

    init {
        val below = panel.bottom - anchor.bottom - GAP
        val above = anchor.y - panel.y - GAP
        val rows = minOf(8, choices.size)
        openUp = below < HEADER + rows * ROW + GAP && above > below
        val space = if (openUp) above else below
        rowLimit = ((space - HEADER - GAP) / ROW).coerceIn(1, rows)
        val height = HEADER + rowLimit * ROW + GAP
        val widest = ceil(choices.maxOf { measure(it.label) }).toInt() + 2 * GAP + BAR + 1 + LABEL_INSET
        val minimum = if (anchor.width < 128) 168 else anchor.width
        val width = maxOf(minimum, minOf(224, widest)).coerceAtMost(panel.width)
        val y = if (openUp) anchor.y - GAP - height else anchor.bottom + GAP
        bounds = ProgramEditorBounds(
            anchor.x.coerceIn(panel.x, panel.right - width),
            y.coerceIn(panel.y, panel.bottom - height), width, height
        )
        list = ProgramEditorBounds(bounds.x + GAP, bounds.y + listTop(), width - 2 * GAP - BAR - 1, rowLimit * ROW)
        filter("")
    }

    private fun listTop(): Int = if (openUp) GAP else HEADER

    fun filter(text: String) {
        val query = text.trim()
        matches = if (query.isEmpty()) choices else choices.filter {
            it.label.contains(query, ignoreCase = true) || it.option.value().asString.contains(query, ignoreCase = true)
        }
        cursor = if (matches.isEmpty()) -1 else matches.indexOfFirst { it.current }.coerceAtLeast(0)
        // The search box stays against the field; only the far edge of the list moves.
        val height = HEADER + visibleRows * ROW + GAP
        bounds = bounds.copy(y = if (openUp) bounds.bottom - height else bounds.y, height = height)
        list = list.copy(y = bounds.y + listTop(), height = visibleRows * ROW)
    }

    fun centeredRow(): Int = clampFirst(cursor - visibleRows / 2)

    fun clampFirst(row: Int): Int = row.coerceIn(0, maxOf(0, matches.size - visibleRows))

    fun move(delta: Int, first: Int): Int {
        if (matches.isEmpty()) return 0
        cursor = (cursor + delta).coerceIn(matches.indices)
        return clampFirst(first.coerceIn(cursor - visibleRows + 1, cursor))
    }

    fun followScroll(first: Int) {
        if (matches.isNotEmpty()) cursor = cursor.coerceIn(first, minOf(matches.lastIndex, first + visibleRows - 1))
    }

    fun rowAt(x: Double, y: Double, scroll: Float): Int {
        if (!list.contains(x, y)) return -1
        val row = ((y - list.y + scroll) / ROW).toInt()
        return if (row in matches.indices) row else -1
    }

    companion object {
        const val HEADER = 21
        const val ROW = 16
        const val GAP = 3
        const val BAR = 5
        const val LABEL_INSET = 10

        fun usesDropdown(count: Int): Boolean = count > 5
    }
}
