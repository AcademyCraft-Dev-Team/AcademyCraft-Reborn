package org.academy.api.client.gui.environment

import net.minecraft.world.item.ItemStack
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.thread.MainThread
import org.academy.api.client.thread.RenderThread

interface UiItemRenderer {
    interface Source {
        val stack: ItemStack
    }

    interface Model {
        val identity: Any
    }

    @MainThread
    fun extract(source: Source): Model?

    @RenderThread
    fun createContext(): Context

    interface Context : AutoCloseable {
        @RenderThread
        fun prepare(guiScale: Float, resourceGeneration: Long, identities: Set<Any>): Slots

        @RenderThread
        fun endFrame()

        @RenderThread
        override fun close()
    }

    fun interface Slots {
        @RenderThread
        fun getOrUpdate(model: Model): Slot?
    }

    data class Slot(
        val view: GpuTextureView,
        val sampler: GpuSampler,
        val u0: Float,
        val v0: Float,
        val u1: Float,
        val v1: Float
    )
}
