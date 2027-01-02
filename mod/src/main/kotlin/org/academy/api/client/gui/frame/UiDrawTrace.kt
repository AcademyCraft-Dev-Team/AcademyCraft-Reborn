package org.academy.api.client.gui.frame

import org.academy.api.client.gui.widget.AbstractWidget

data class DrawOccurrence(
    val frameId: Long,
    val root: UiSampleWindow.Root,
    val nodeId: Long,
    val mountGeneration: Long,
    val path: String,
    val ordinal: Int
)

data class DrawSource(val occurrence: DrawOccurrence, val commandIndex: Int, val expansionIndex: Int)

internal class UiDrawTrace(frameId: Long, root: UiSampleWindow.Root) {
    val host = DrawOccurrence(frameId, root, 0, 0, root.rootId, 0)
    val occurrences = mutableListOf<DrawOccurrence>()
    private val nextOrdinal = mutableMapOf<Pair<Long, Long>, Int>()

    fun enter(widget: AbstractWidget, parent: DrawOccurrence): DrawOccurrence {
        val key = widget.nodeId to widget.mountGeneration
        val ordinal = nextOrdinal.getOrDefault(key, 0)
        nextOrdinal[key] = ordinal + 1
        val path = if (widget.name.isEmpty()) parent.path else "${parent.path}/${widget.name}"
        return DrawOccurrence(host.frameId, host.root, key.first, key.second, path, ordinal).also(occurrences::add)
    }
}
