package org.academy.api.client.gui.render

import org.academy.api.client.gui.command.ItemStackDrawCommand
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.environment.UiItemRenderer
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.thread.RenderThread

internal class ItemCommandResolver : AutoCloseable {
    private class Active(val host: UiEnvironment, val renderer: UiItemRenderer) : AutoCloseable {
        val context = renderer.createContext()
        var frame: Long? = null

        fun finish() {
            if (frame == null) return
            frame = null
            context.endFrame()
        }

        override fun close() = context.use { finish() }
    }

    private var active: Active? = null
    private var closed = false

    @RenderThread
    fun prepare(recording: UiRecording): List<SubmittedCommand> {
        check(!closed)
        val host = UiEnvironment.get()
        val renderer = host.itemRenderer
        try {
            active?.let {
                if (it.host !== host || it.renderer !== renderer) release()
                else if (it.frame != recording.frameId) it.finish()
            }
            val commands = recording.commands
            if (commands.none { it.command is ItemStackDrawCommand }) return commands
            val identities = mutableSetOf<Any>()
            for (submitted in commands) {
                val item = submitted.command as? ItemStackDrawCommand ?: continue
                if (item.belongsTo(host, renderer)) identities.add(item.model.identity)
            }
            if (renderer == null || identities.isEmpty()) return commands.filterNot { it.command is ItemStackDrawCommand }

            UiSampleWindow.count("itemModels", identities.size)
            val current = active ?: Active(host, renderer).also { active = it }
            current.frame = recording.frameId
            val slots = current.context.prepare(recording.guiScale, recording.resourceGeneration, identities)
            return commands.mapNotNull { submitted ->
                val item = submitted.command as? ItemStackDrawCommand ?: return@mapNotNull submitted
                if (!item.belongsTo(host, renderer)) return@mapNotNull null
                val slot = slots.getOrUpdate(item.model)
                if (slot == null) {
                    UiSampleWindow.count("itemSlotMisses", 1)
                    return@mapNotNull null
                }
                submitted.copy(command = item.resolve(slot))
            }
        } catch (failure: Throwable) {
            runCatching { release() }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    private fun release() {
        val previous = active
        active = null
        previous?.close()
    }

    override fun close() {
        closed = true
        release()
    }
}
