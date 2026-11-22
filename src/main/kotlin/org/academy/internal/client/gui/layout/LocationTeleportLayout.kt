package org.academy.internal.client.gui.layout

internal data class LocationTeleportRect(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height

    fun contains(mouseX: Double, mouseY: Double): Boolean =
        mouseX >= x && mouseX < right && mouseY >= y && mouseY < bottom

    fun inset(x: Int, y: Int): LocationTeleportRect =
        LocationTeleportRect(this.x + x, this.y + y, width - x * 2, height - y * 2)

    fun columns(count: Int, gap: Int = 4): List<LocationTeleportRect> {
        val available = width - gap * (count - 1)
        return List(count) { index ->
            val start = available * index / count
            val end = available * (index + 1) / count
            LocationTeleportRect(x + start + index * gap, y, end - start, height)
        }
    }
}

internal enum class LocationTeleportPage { LIST, DETAIL, ADD }

internal data class LocationTeleportListLayout(val panel: LocationTeleportRect, val rows: LocationTeleportRect) {
    val visibleRows: Int get() = rows.height / ROW_HEIGHT
    val track: LocationTeleportRect get() = LocationTeleportRect(rows.right + 2, rows.y, 3, visibleRows * ROW_HEIGHT)

    fun row(slot: Int): LocationTeleportRect =
        LocationTeleportRect(rows.x, rows.y + slot * ROW_HEIGHT, rows.width, ROW_HEIGHT - 1)

    fun rowAt(mouseX: Double, mouseY: Double): Int? {
        if (!rows.contains(mouseX, mouseY)) return null
        val slot = ((mouseY - rows.y) / ROW_HEIGHT).toInt()
        return slot.takeIf { it < visibleRows && row(it).contains(mouseX, mouseY) }
    }

    fun removeActions(row: LocationTeleportRect, confirming: Boolean): List<LocationTeleportRect> {
        val width = if (confirming) 90 else 44
        return LocationTeleportRect(row.right - width - 2, row.y + 1, width, row.height - 2)
            .columns(if (confirming) 2 else 1)
    }

    private companion object {
        const val ROW_HEIGHT = 18
    }
}

internal data class LocationTeleportDetailLayout(val panel: LocationTeleportRect) {
    val name = LocationTeleportRect(panel.x + 6, panel.y + 6, panel.width - 12, 10)
    val dimension = name.copy(y = panel.y + 20)
    val coordinates = name.copy(y = panel.y + 33, height = 22).columns(3)
    val switches = LocationTeleportRect(panel.x + 6, panel.bottom - 24, panel.width - 12, 20).columns(2)
}

internal data class LocationTeleportFormLayout(val panel: LocationTeleportRect) {
    val mode = LocationTeleportRect(panel.x + 6, panel.y + 6, panel.width - 12, 20).columns(2)
    val name = LocationTeleportRect(panel.x + 6, panel.y + 30, panel.width - 12, 18)
    val coordinates = name.copy(y = panel.y + 52).columns(3)
    val error = name.copy(y = panel.y + 74, height = 10)
}

internal data class LocationTeleportLayout(
    val panel: LocationTeleportRect,
    val title: LocationTeleportRect,
    val footer: List<LocationTeleportRect>,
    val tabs: List<LocationTeleportRect> = emptyList(),
    val marks: LocationTeleportListLayout? = null,
    val detail: LocationTeleportDetailLayout? = null,
    val form: LocationTeleportFormLayout? = null
) {
    val restricted: Boolean get() = marks == null && detail == null && form == null
}

internal fun buildLocationTeleportLayout(width: Int, height: Int, page: LocationTeleportPage): LocationTeleportLayout {
    val panelWidth = (width - 8).coerceIn(0, 420)
    val panelHeight = (height - 8).coerceIn(0, 236)
    val panel = LocationTeleportRect((width - panelWidth) / 2, (height - panelHeight) / 2, panelWidth, panelHeight)
    val title = LocationTeleportRect(panel.x + 8, panel.y + 8, (panel.width - 16).coerceAtLeast(0), 10)
    val footer = LocationTeleportRect(panel.x + 8, panel.bottom - 26, title.width, 20)
    if (panel.width < 232 || panel.height < 168) return LocationTeleportLayout(panel, title, listOf(footer))

    val compact = panel.width < 360
    val adding = page == LocationTeleportPage.ADD
    val tabs = if (compact && !adding) title.copy(y = panel.y + 28, height = 20).columns(2) else emptyList()
    val bodyTop = panel.y + if (tabs.isEmpty()) 29 else 54
    val body = LocationTeleportRect(title.x, bodyTop, title.width, footer.y - bodyTop - 5)
    if (adding) return LocationTeleportLayout(panel, title, footer.columns(2), form = LocationTeleportFormLayout(body))

    val listWidth = if (compact) body.width else body.width * 2 / 5
    val marks = if (!compact || page == LocationTeleportPage.LIST) {
        val list = body.copy(width = listWidth)
        LocationTeleportListLayout(list, LocationTeleportRect(list.x + 3, list.y + 18, list.width - 11, list.height - 21))
    } else null
    val detail = if (!compact || page == LocationTeleportPage.DETAIL) {
        val left = if (compact) body.x else body.x + listWidth + 6
        LocationTeleportDetailLayout(LocationTeleportRect(left, body.y, body.right - left, body.height))
    } else null
    return LocationTeleportLayout(panel, title, footer.columns(4), tabs, marks, detail)
}
