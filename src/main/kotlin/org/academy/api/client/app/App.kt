package org.academy.api.client.app

import net.minecraft.resources.Identifier
import org.academy.api.client.gui.widget.WidgetContext

interface App {
    fun createContext(): WidgetContext

    fun name(): String

    fun icon(): Identifier

    /** Evaluated when opening the launcher or following an app link. */
    interface Conditional : App {
        fun isAvailable(): Boolean
    }

    /** An optional section, skill or device selected by another app. */
    interface Targeted : App {
        fun createContext(target: Identifier): WidgetContext
    }
}
