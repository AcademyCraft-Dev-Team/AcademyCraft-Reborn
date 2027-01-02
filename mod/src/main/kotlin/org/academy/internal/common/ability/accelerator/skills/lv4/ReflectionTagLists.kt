package org.academy.internal.common.ability.accelerator.skills.lv4

import org.academy.internal.client.gui.layout.ReflectionFilterLayout.Body
import org.misaka.MisakaNetworkClient
import java.util.*

internal class ReflectionTagLists {
    class Column(val restore: Boolean) {
        val heading = if (restore) "tags.removed" else "tags.current"
        val action = if (restore) "tags.restore" else "remove"
        var rows = emptyList<IndexedValue<String>>()
        var scroll = 0
        var selected: Int? = null
    }

    val columns = listOf(Column(false), Column(true))
    private var snapshot: ReflectionTags.Snapshot? = null
    val status: String get() = "tags.status." + (snapshot?.result()?.name?.lowercase(Locale.ROOT) ?: "loading")

    fun update(view: ReflectionTags.Snapshot, query: String, body: Body?) {
        snapshot = view
        filter(query, false)
        body?.let(::clamp)
    }

    fun filter(query: String, resetScroll: Boolean = true) {
        val view = snapshot ?: return
        for (column in columns) {
            val tags = if (column.restore) view.removed() else view.current()
            column.rows = tags.withIndex().filter { it.value.contains(query, ignoreCase = true) }
            column.selected = null
            if (resetScroll) column.scroll = 0
        }
    }

    fun clamp(body: Body) {
        for ((i, column) in columns.withIndex()) {
            column.scroll = column.scroll.coerceIn(0, body.tagPanes[i].list.maxScroll(column.rows.size))
        }
    }

    fun scroll(body: Body, x: Double, y: Double, step: Int) {
        for ((i, column) in columns.withIndex()) {
            val list = body.tagPanes[i].list
            if (list.viewport.contains(x, y)) column.scroll =
                (column.scroll + step).coerceIn(0, list.maxScroll(column.rows.size))
        }
    }

    fun refresh() {
        columns.forEach { it.selected = null }
        MisakaNetworkClient.send(ReflectionTags.ActionPacket.request())
    }

    fun click(body: Body, x: Double, y: Double): Boolean {
        if (body.tagRefresh.contains(x, y)) {
            refresh()
            return true
        }
        val view = snapshot ?: return false
        for ((i, column) in columns.withIndex()) {
            val pane = body.tagPanes[i]
            if (pane.action.contains(x, y)) {
                val index = column.selected ?: return false
                column.selected = null
                MisakaNetworkClient.send(ReflectionTags.ActionPacket(view.revision(), index, column.restore))
                return true
            }
            val row = pane.list.rowAt(x, y) ?: continue
            val entry = column.rows.getOrNull(column.scroll + row) ?: return false
            columns.forEach { it.selected = null }
            column.selected = entry.index
            return true
        }
        return false
    }
}
