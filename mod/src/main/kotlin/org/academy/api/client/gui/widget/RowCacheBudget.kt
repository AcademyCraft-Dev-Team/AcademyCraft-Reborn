package org.academy.api.client.gui.widget

class RowCacheBudget internal constructor() {
    private val rows = LinkedHashMap<AbstractWidget, Long>(16, 0.75f, true)

    var limitBytes = 2L * 1024 * 1024
        set(value) {
            require(value >= 0L)
            field = value
            trim()
        }
    var retainedBytes = 0L
        private set
    var peakBytes = 0L
        private set
    var evictions = 0L
        private set

    internal fun touch(row: AbstractWidget) {
        if (row.rowCacheOwner !== this) row.rowCacheOwner?.remove(row)
        val size = row.drawingSize()
        if (size == 0L) {
            remove(row)
            return
        }
        row.rowCacheOwner = this
        retainedBytes += size - (rows.put(row, size) ?: 0L)
    }

    internal fun remove(row: AbstractWidget) {
        val bytes = rows.remove(row) ?: return
        row.rowCacheOwner = null
        retainedBytes -= bytes
    }

    internal fun trim() {
        while (retainedBytes > limitBytes) {
            val row = rows.firstEntry().key
            remove(row)
            row.discardDrawing()
            evictions++
        }
        peakBytes = maxOf(peakBytes, retainedBytes)
    }

    private fun AbstractWidget.drawingSize(): Long {
        var size = drawingBytes
        if (this is WidgetContainer) {
            for (child in children.values) if (child is AbstractWidget) size += child.drawingSize()
        }
        return size
    }
}
