package org.academy.api.client.gui.frame

import org.academy.api.client.gui.animation.AnimationManager
import org.academy.api.client.gui.frame.UiSampleWindow.Companion.timed
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.render.UiRetirementQueue
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.academy.api.client.util.Chase
import java.util.concurrent.CopyOnWriteArrayList

object UiFrame {
    private class Registration(val callback: () -> Unit) {
        var active = true
    }

    private val callbacks = CopyOnWriteArrayList<Registration>()
    private val recorders = CopyOnWriteArrayList<Registration>()
    private val framePublications = CopyOnWriteArrayList<Registration>()
    private var frameId = 0L
    internal val callbackCount get() = callbacks.size
    internal val currentFrameId: Long
        get() = frameId

    fun post(callback: () -> Unit): () -> Unit {
        return register(callbacks, callback)
    }

    internal fun afterUpdate(callback: () -> Unit): () -> Unit {
        return register(recorders, callback)
    }

    internal fun postAtFrameStart(callback: () -> Unit): () -> Unit {
        return register(framePublications, callback)
    }

    private fun register(queue: CopyOnWriteArrayList<Registration>, callback: () -> Unit): () -> Unit {
        val registration = Registration(callback)
        queue.add(registration)
        return {
            registration.active = false
            queue.remove(registration)
        }
    }

    fun onGameFrame() = onFrame()

    fun onFrame() {
        frameId++
        UiClock.at(UiClock.nanos()) {
            timed(Stage.UPDATE) {
                UiRetirementQueue.shared.poll()
                publishFrameStart()
                AnimationManager.onFrameUpdate()
                update()
            }
            for (entry in recorders) if (entry.active) entry.callback()
        }
    }

    private fun publishFrameStart() {
        org.academy.api.client.gui.text.atlas.AtlasManager.trim(frameId)
        GlyphSignal.beginFrame()
        val snapshot = framePublications.toList()
        for (entry in snapshot) {
            if (entry.active) {
                entry.active = false
                framePublications.remove(entry)
                entry.callback()
            }
        }
    }

    private fun update() {
        Chase.tick()
        for (entry in callbacks) if (entry.active) entry.callback()
    }

    fun clear() {
        callbacks.forEach { it.active = false }
        callbacks.clear()
        recorders.forEach { it.active = false }
        recorders.clear()
        framePublications.forEach { it.active = false }
        framePublications.clear()
        Chase.reset()
        frameId = 0L
    }
}
