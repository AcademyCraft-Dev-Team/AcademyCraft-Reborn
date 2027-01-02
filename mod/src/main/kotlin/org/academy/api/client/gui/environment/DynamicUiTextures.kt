package org.academy.api.client.gui.environment

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.render.UiContext

class DynamicUiTextures(private val retire: (AutoCloseable) -> Unit = { UiContext.retire(it) }) : AutoCloseable {
    private class Entry(val binding: ResolvedTexture, val owner: AutoCloseable)

    private val current = mutableMapOf<ResourceLocation, Entry>()
    private val pending = mutableMapOf<ResourceLocation, Entry>()
    private var cancel: (() -> Unit)? = null

    operator fun get(id: ResourceLocation): ResolvedTexture? = current[id]?.binding

    fun stage(id: ResourceLocation, binding: ResolvedTexture, owner: AutoCloseable) {
        pending.put(id, Entry(binding, owner))?.let { retire(it.owner) }
        if (cancel == null) cancel = UiFrame.postAtFrameStart {
            cancel = null
            for ((key, value) in pending) current.put(key, value)?.let { retire(it.owner) }
            pending.clear()
        }
    }

    fun remove(id: ResourceLocation) {
        val queued = pending.remove(id)
        val published = current.remove(id)
        if (queued == null && published == null) return
        val failures = UiFailures()
        if (queued != null) failures.attempt { retire(queued.owner) }
        if (published != null) {
            failures.attempt { UiContext.invalidateAllResources() }
            failures.attempt { retire(published.owner) }
        }
        failures.throwIfAny()
    }

    override fun close() {
        cancel?.invoke()
        cancel = null
        val owners = pending.values + current.values
        pending.clear()
        current.clear()
        val failures = UiFailures()
        for (entry in owners) failures.attempt { retire(entry.owner) }
        failures.throwIfAny()
    }
}
