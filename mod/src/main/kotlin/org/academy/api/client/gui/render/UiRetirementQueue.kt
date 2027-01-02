package org.academy.api.client.gui.render

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.commands.GpuFence
import org.academy.AcademyCraft
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.thread.runOnRenderThread
import java.util.concurrent.ConcurrentLinkedQueue

internal class UiRetirementQueue(private val createFence: () -> GpuFence) {
    private class Group(val fence: GpuFence, val resources: List<AutoCloseable>)

    private val pending = ConcurrentLinkedQueue<AutoCloseable>()
    private val groups = ArrayDeque<Group>()

    fun retire(resource: AutoCloseable) {
        pending.add(resource)
    }

    fun poll() {
        if (pending.isEmpty() && groups.isEmpty()) return
        runOnRenderThread {
            val failures = UiFailures()
            while (groups.isNotEmpty() && groups.first().fence.awaitCompletion(0)) release(
                groups.removeFirst(),
                failures
            )
            failures.throwIfAny()
            if (pending.isNotEmpty()) {
                val resources = pending.toList()
                val fence = try {
                    createFence()
                } catch (failure: Exception) {
                    logger.warn("UI resource retirement delayed", failure)
                    return@runOnRenderThread
                }
                repeat(resources.size) { pending.remove() }
                groups.addLast(Group(fence, resources))
            }
        }
    }

    fun shutdown() {
        val failures = UiFailures()
        while (groups.isNotEmpty()) release(groups.removeFirst(), failures)
        while (true) {
            val resource = pending.poll() ?: break
            failures.attempt(resource::close)
        }
        failures.throwIfAny()
    }

    private fun release(group: Group, failures: UiFailures) {
        failures.attempt(group.fence::close)
        for (resource in group.resources) failures.attempt(resource::close)
    }

    companion object {
        private val logger = AcademyCraft.getLogger()
        val shared = UiRetirementQueue { RenderSystem.getDevice().createCommandEncoder().createFence() }
    }
}
