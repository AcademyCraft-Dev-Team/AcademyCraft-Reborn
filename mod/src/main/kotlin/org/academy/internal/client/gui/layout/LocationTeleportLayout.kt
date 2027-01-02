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

internal data class LocationTeleportListLayout(val panel: LocationTeleportRect) {
    val heading = LocationTeleportRect(panel.x + 6, panel.y + 6, panel.width - 12, 10)
    val rows = LocationTeleportRect(heading.x, heading.bottom + 4, heading.width, panel.bottom - heading.bottom - 20)
    val visibleRows: Int get() = rows.height / ROW_STEP
    val track: LocationTeleportRect get() = LocationTeleportRect(rows.right + 2, rows.y, 2, visibleRows * ROW_STEP)

    fun row(slot: Int): LocationTeleportRect =
        LocationTeleportRect(rows.x, rows.y + slot * ROW_STEP, rows.width, ROW_STEP - 3)

    fun rowAt(mouseX: Double, mouseY: Double): Int? {
        if (!rows.contains(mouseX, mouseY)) return null
        val slot = ((mouseY - rows.y) / ROW_STEP).toInt()
        return slot.takeIf { it < visibleRows && row(it).contains(mouseX, mouseY) }
    }

    fun hint(visible: Int): LocationTeleportRect =
        heading.copy(y = rows.y + visible * ROW_STEP + 2)

    private companion object {
        const val ROW_STEP = 21
    }
}

internal data class LocationTeleportDetailLayout(val panel: LocationTeleportRect) {
    private val rowHeight = when {
        panel.height >= 128 -> 18
        panel.height >= 116 -> 16
        else -> 15
    }
    val name = LocationTeleportRect(panel.x + 6, panel.y + 6, panel.width - 12, 10)
    val dimension = name.copy(y = panel.y + (if (rowHeight == 18) 20 else 17), height = rowHeight)
    val coordinates = dimension.copy(y = dimension.bottom + 3)
    val separator = coordinates.copy(y = coordinates.bottom + 4, height = 1)
    val quick = dimension.copy(y = separator.bottom + 4)
    val defensive = quick.copy(y = quick.bottom + 3)
    val remove = defensive.copy(y = defensive.bottom + 2, height = 16)
    val removalActions = remove.columns(2)
}

internal data class LocationTeleportFormLayout(val panel: LocationTeleportRect) {
    val heading = LocationTeleportRect(panel.x + 6, panel.y + 6, panel.width - 12, 10)
    val mode = heading.copy(y = heading.bottom + 4, height = 20).columns(2)
    val name = heading.copy(y = panel.y + 48, height = 18)
    val coordinates = name.copy(y = name.bottom + 5).columns(3)
    val error = name.copy(y = name.bottom + 27, height = 10)
}

internal data class LocationTeleportHeaderWidths(val refresh: Int, val close: Int, val guide: Int)

internal data class LocationTeleportLayout(
    val panel: LocationTeleportRect,
    val title: LocationTeleportRect,
    val headerRule: LocationTeleportRect,
    val footerRule: LocationTeleportRect,
    val footerPrimary: LocationTeleportRect,
    val footerSecondary: LocationTeleportRect? = null,
    val refresh: LocationTeleportRect? = null,
    val close: LocationTeleportRect? = null,
    val tabs: List<LocationTeleportRect> = emptyList(),
    val splitRule: LocationTeleportRect? = null,
    val marks: LocationTeleportListLayout? = null,
    val detail: LocationTeleportDetailLayout? = null,
    val form: LocationTeleportFormLayout? = null
) {
    val restricted: Boolean get() = marks == null && detail == null && form == null
}

internal fun buildLocationTeleportLayout(
    width: Int, height: Int, page: LocationTeleportPage, header: LocationTeleportHeaderWidths
): LocationTeleportLayout {
    val horizontalInset = (width / 32).coerceIn(6, 20)
    val panelWidth = (width - horizontalInset * 2).coerceIn(0, 600)
    val compact = panelWidth < 365
    val panelHeight = (height - 12).coerceIn(0, (panelWidth * 43 / 100).coerceIn(186, 244))
    val panel = LocationTeleportRect((width - panelWidth) / 2, (height - panelHeight) / 2, panelWidth, panelHeight)
    val title = LocationTeleportRect(panel.x + 6, panel.y + 6, (panel.width - 12).coerceAtLeast(0), 10)
    val headerRule = LocationTeleportRect(panel.x, panel.y + 22, panel.width, 1)
    val footerRule = headerRule.copy(y = panel.bottom - 28)
    val primaryWidth = minOf(82, title.width)
    val primary = LocationTeleportRect(title.right - primaryWidth, footerRule.y + 4, primaryWidth, 20)
    val minHeight = if (compact) 184 else 164
    if (panel.width < 232 || panel.height < minHeight) {
        return LocationTeleportLayout(panel, title, headerRule, footerRule, primary)
    }

    val adding = page == LocationTeleportPage.ADD
    val close = LocationTeleportRect(panel.right - header.guide - header.close, panel.y + 3, header.close, 16)
    val refresh = if (adding) null else close.copy(x = close.x - header.refresh - 6, width = header.refresh)
    val headerTitle = title.copy(width = (refresh ?: close).x - title.x - 6)
    val secondary = LocationTeleportRect(title.x, primary.y, 96, primary.height)
    val body = LocationTeleportRect(panel.x, headerRule.bottom, panel.width, footerRule.y - headerRule.bottom)
    if (adding) {
        return LocationTeleportLayout(
            panel, headerTitle, headerRule, footerRule, primary, secondary, close = close,
            form = LocationTeleportFormLayout(body.inset(6, 2))
        )
    }

    val tabs = if (compact) LocationTeleportRect(title.x, body.y + 3, title.width, 16).columns(2) else emptyList()
    val content = if (compact) body.copy(y = body.y + 21, height = body.height - 21) else body
    val railWidth = maxOf(126, content.width * 31 / 100)
    val split = if (compact) null else LocationTeleportRect(content.right - railWidth - 1, content.y, 1, content.height)
    val marks = if (!compact || page == LocationTeleportPage.LIST) {
        LocationTeleportListLayout(if (split == null) content else content.copy(width = split.x - content.x))
    } else null
    val detail = if (!compact || page == LocationTeleportPage.DETAIL) {
        LocationTeleportDetailLayout(if (split == null) content else content.copy(x = split.right, width = railWidth))
    } else null
    return LocationTeleportLayout(
        panel, headerTitle, headerRule, footerRule, primary, secondary, refresh, close,
        tabs, split, marks, detail
    )
}
