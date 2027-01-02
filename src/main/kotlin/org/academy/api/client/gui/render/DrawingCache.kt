package org.academy.api.client.gui.render

import org.academy.AcademyCraft
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.widget.AbstractWidget
import org.academy.api.client.gui.widget.WidgetContainer

internal class DrawingCache {
    class Drawing(val commands: List<SubmittedCommand>, val regions: List<BlurRegion>)

    private val placements = DrawingPlacements()
    private var root: AbstractWidget? = null
    private var mount = 0L
    private var generation = 0L
    private var viewport: RenderViewport? = null
    private var scale = 0f
    private var renderGeneration = 0L
    private var previous: Drawing? = null

    fun clear() {
        root = null
        previous = null
        placements.clear()
    }

    fun record(
        widget: WidgetContainer, rootGeneration: Long, target: RenderViewport, guiScale: Float,
        mode: RenderMode, defaultRenderer: Boolean, overlay: ((Canvas) -> Unit)? = null,
        draw: (Canvas) -> Unit
    ): Drawing {
        val node = (widget as? AbstractWidget)?.takeIf {
            defaultRenderer && mode == RenderMode.NORMAL && !AcademyCraft.DEBUG_UI &&
                    !(UiSampleWindow.active.isBound && UiSampleWindow.active.get().trace != null)
        }
        val old = viewport
        if (node == null) {
            clear()
        } else if (root !== node || mount != node.mountGeneration || generation != rootGeneration ||
            scale != guiScale || old == null || old.width != target.width || old.height != target.height ||
            old.logicalWidth != target.logicalWidth || old.logicalHeight != target.logicalHeight
        ) {
            clear()
            root = node
            mount = node.mountGeneration
            generation = rootGeneration
            viewport = target
            scale = guiScale
        }

        val cached = previous
        if (cached != null && overlay == null && renderGeneration == node?.renderGeneration && placements.canReuseFrame) {
            UiSampleWindow.count("frameReuseHits", 1)
            return cached
        }
        previous = null
        UiSampleWindow.count("frameReuseMisses", 1)
        val context = Canvas(mode, target)
        val before = node?.renderGeneration
        context.recordWith(if (node != null) placements else null) { draw(context) }
        overlay?.invoke(context)
        val drawing = Drawing(context.commands.toList(), context.blurRegions.toList())
        if (overlay == null && before != null && before == node.renderGeneration && placements.isStatic) {
            renderGeneration = before
            previous = drawing
        }
        return drawing
    }
}
