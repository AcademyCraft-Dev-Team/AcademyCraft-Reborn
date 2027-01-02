package org.academy.api.client.hud

import org.academy.api.client.ability.ClientAddonHooks.AddonHudOverlay
import org.academy.api.client.gui.widget.WidgetContainer

interface HudLayer {
    fun id(): String
    fun root(): WidgetContainer
    fun initMain() = Unit
    fun rebuildLayout() = Unit
    fun onRemoved() = Unit
}

enum class HudPlacement { BEFORE_GUI, AFTER_HOTBAR }

object HudLayers {
    internal class Registration(val layer: HudLayer, val placement: HudPlacement) {
        @Volatile
        var active = true
    }

    internal class Snapshot(val entries: List<Registration>) {
        val layers: List<HudLayer> = java.util.List.copyOf(entries.map { it.layer })
        val beforeGui = entries.filter { it.placement == HudPlacement.BEFORE_GUI }
        val afterHotbar = entries.filter { it.placement == HudPlacement.AFTER_HOTBAR }
    }

    @Volatile
    internal var snapshot = Snapshot(emptyList())
        private set

    @JvmStatic
    fun registered(): List<HudLayer> = snapshot.layers

    @JvmStatic
    fun register(layer: HudLayer) = register(layer, HudPlacement.BEFORE_GUI)

    @JvmStatic
    @Synchronized
    fun register(layer: HudLayer, placement: HudPlacement) {
        val id = layer.id()
        require(id.isNotBlank())
        require(layer !is AddonHudOverlay || placement == HudPlacement.BEFORE_GUI) {
            "Custom HUD overlays require the main render target"
        }
        for (entry in snapshot.entries) {
            if (entry.layer === layer) {
                require(entry.placement == placement) { "Unregister HUD layer $id before changing its placement" }
                return
            }
            require(entry.layer.id() != id) { "Duplicate HUD layer $id" }
        }
        snapshot = Snapshot(snapshot.entries + Registration(layer, placement))
    }

    @JvmStatic
    @Synchronized
    fun unregister(layer: HudLayer) {
        val entry = snapshot.entries.firstOrNull { it.layer === layer } ?: return
        entry.active = false
        snapshot = Snapshot(snapshot.entries - entry)
    }
}
