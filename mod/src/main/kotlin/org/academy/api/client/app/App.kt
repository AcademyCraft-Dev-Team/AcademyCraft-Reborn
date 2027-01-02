package org.academy.api.client.app

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.widget.WidgetContext

interface App {
    enum class Transition { CROSSFADE, FADE_THROUGH }

    val transition: Transition get() = Transition.CROSSFADE

    fun createContext(): WidgetContext

    fun name(): String

    fun icon(): ResourceLocation

    interface Conditional : App {
        fun isAvailable(): Boolean
    }

    interface Targeted : App {
        fun createContext(target: ResourceLocation): WidgetContext
    }
}
