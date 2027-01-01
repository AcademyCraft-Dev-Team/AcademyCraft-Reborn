package org.academy.internal.client.hud

import com.mojang.blaze3d.pipeline.RenderTarget
import org.academy.api.client.ability.ClientAddonHooks.AddonHudOverlay
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.hud.HudLayers
import org.academy.api.client.hud.HudLayers.Registration

internal class HudLayerHost : AutoCloseable {
    private class Mounted(val root: WidgetContainer) : AutoCloseable {
        private var context: UiContext? = null
        private var pending = false
        private val stopWatchingMounts = root.addOnAttach(::discard)

        fun record(mouseX: Double, mouseY: Double, partialTick: Float) {
            if (!root.isAttached()) return
            val ui = context ?: UiContext().also { context = it }
            pending = true
            ui.perform(root, mouseX, mouseY, partialTick)
        }

        fun submit(target: RenderTarget) {
            if (!pending || !root.isAttached()) return
            pending = false
            checkNotNull(context).upload(target, false)
        }

        fun discard() {
            if (!pending) return
            pending = false
            val previous = context
            context = null
            previous?.close()
        }

        override fun close() {
            val failures = UiFailures()
            failures.attempt(stopWatchingMounts)
            failures.attempt(root::dispatchDetached)
            failures.attempt { context?.close() }
            failures.throwIfAny()
        }
    }

    private val mounted = mutableMapOf<Registration, Mounted>()
    private var current = HudLayers.Snapshot(emptyList())
    val installed get() = current.layers
    val hasAfterHotbar get() = current.afterHotbar.any { it.active }

    fun sync() = install(HudLayers.snapshot)

    private fun install(next: HudLayers.Snapshot) {
        if (current === next) return
        val retained = current.entries.filterTo(mutableListOf()) { it in next.entries }
        val failures = UiFailures()
        for (entry in current.entries) {
            if (entry !in retained) failures.attempt { remove(entry) }
        }
        try {
            failures.throwIfAny()
            for (entry in next.entries) {
                if (entry in retained) continue
                try {
                    val layer = entry.layer
                    layer.initMain()
                    if (layer !is AddonHudOverlay) {
                        val mount = Mounted(layer.root())
                        mounted[entry] = mount
                        mount.root.dispatchAttached()
                    }
                    retained += entry
                } catch (error: Throwable) {
                    runCatching { remove(entry) }.onFailure(error::addSuppressed)
                    throw error
                }
            }
            current = next
        } catch (error: Throwable) {
            current = HudLayers.Snapshot(retained)
            throw error
        }
    }

    private fun remove(entry: Registration) {
        AutoCloseable(entry.layer::onRemoved).use { mounted.remove(entry)?.close() }
    }

    fun rebuildLayouts() {
        val failures = UiFailures()
        failures.attempt(::finishFrame)
        for (entry in current.entries) failures.attempt(entry.layer::rebuildLayout)
        failures.throwIfAny()
    }

    fun record(mouseX: Double, mouseY: Double, partialTick: Float, afterHotbar: Boolean = false) {
        for (entry in current.beforeGui) {
            val layer = entry.layer
            if (layer is AddonHudOverlay) layer.perform(mouseX, mouseY, partialTick)
            else if (entry.active) mounted.getValue(entry).record(mouseX, mouseY, partialTick)
        }
        if (afterHotbar) {
            for (entry in current.afterHotbar) {
                if (entry.active) mounted.getValue(entry).record(mouseX, mouseY, partialTick)
            }
        }
    }

    fun submit(target: RenderTarget) {
        for (entry in current.beforeGui) {
            val layer = entry.layer
            if (layer is AddonHudOverlay) layer.render(target)
            else if (entry.active) mounted.getValue(entry).submit(target)
        }
    }

    fun submitAfterHotbar(target: RenderTarget) {
        for (entry in current.afterHotbar) {
            if (entry.active) mounted.getValue(entry).submit(target)
        }
    }

    fun finishFrame() {
        val failures = UiFailures()
        for (mount in mounted.values) failures.attempt(mount::discard)
        failures.throwIfAny()
    }

    override fun close() = install(HudLayers.Snapshot(emptyList()))
}
