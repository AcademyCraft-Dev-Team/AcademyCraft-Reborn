package org.academy.api.client.gui.environment

import net.minecraft.world.item.ItemStack
import org.academy.api.client.gui.render.GuiItemAtlas
import org.academy.api.client.gui.render.ItemAtlasCache
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.Graphics
import kotlin.math.ceil

internal class MinecraftItemRenderer : UiItemRenderer {
    private class Model(val stack: ItemStack) : UiItemRenderer.Model {
        override val identity get() = this
        override fun equals(other: Any?) = other is Model && ItemStack.isSameItemSameComponents(stack, other.stack)
        override fun hashCode() = ItemStack.hashItemAndComponents(stack)
    }

    override fun extract(source: UiItemRenderer.Source): UiItemRenderer.Model = Model(source.stack.copy())

    override fun createContext(): UiItemRenderer.Context = Context()

    private class Context : UiItemRenderer.Context {
        private val cache = ItemAtlasCache(
            GuiItemAtlas::suggestedSize, ::GuiItemAtlas, GuiItemAtlas::endFrame, UiContext::retire
        )

        override fun prepare(guiScale: Float, resourceGeneration: Long, identities: Set<Any>): UiItemRenderer.Slots {
            val slotSize = ceil(16f * guiScale).toInt().coerceAtLeast(16)
            val atlas = cache.prepare(slotSize, resourceGeneration, identities.size) { it.tryPrepareFor(identities) }
            val entries = atlas.render(identities.associateWith { (it as Model).stack })
            val sampler = Graphics.getSamplerCache().getRepeat(FilterMode.NEAREST)
            return UiItemRenderer.Slots { model ->
                entries[model.identity]?.let {
                    UiItemRenderer.Slot(it.textureView, sampler, it.u0, it.v0, it.u1, it.v1)
                }
            }
        }

        override fun endFrame() = cache.endFrame()

        override fun close() = cache.close()
    }
}
