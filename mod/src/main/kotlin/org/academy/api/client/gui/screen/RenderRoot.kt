package org.academy.api.client.gui.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import org.academy.api.client.gui.widget.WidgetContainer

interface RenderRoot {
    val root: WidgetContainer

    val rootGeneration: Long
        get() = 0L

    fun extractUiLayer(graphics: GuiGraphicsExtractor): Boolean = ScreenDispatcher.extractLayer(this, graphics)

    fun cancelScreenPointer() = root.cancelPointerCapture()
}

internal val RenderRoot.readyForExtraction: Boolean
    get() = this !is ScreenUiHost || root.isAttached()

internal fun RenderRoot.acceptsGeneration(generation: Long): Boolean =
    readyForExtraction && (rootGeneration == 0L || rootGeneration == generation)

internal class ScreenPointer(private val screen: RenderRoot) {
    private var generation = -1L
    private var active = false

    fun update(foreground: Boolean): Boolean {
        if (active == foreground && generation == screen.rootGeneration) return false
        generation = screen.rootGeneration
        active = foreground
        if (!foreground) screen.cancelScreenPointer()
        return foreground
    }
}
