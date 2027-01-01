package org.academy.api.client.gui.environment

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.render.GuiItemAtlas
import net.minecraft.client.renderer.item.TrackingItemStackRenderState
import net.minecraft.world.item.ItemDisplayContext
import org.academy.api.client.gui.render.ItemAtlasCache
import org.academy.api.client.gui.render.UiContext
import kotlin.math.ceil

internal class MinecraftItemRenderer : UiItemRenderer {
    private class Model(val state: TrackingItemStackRenderState) : UiItemRenderer.Model {
        override val identity: Any get() = state.modelIdentity
    }

    override fun extract(source: UiItemRenderer.Source): UiItemRenderer.Model {
        val mc = Minecraft.getInstance()
        val state = TrackingItemStackRenderState()
        mc.itemModelResolver.updateForTopItem(state, source.stack, ItemDisplayContext.GUI, mc.level, mc.player, 0)
        return Model(state)
    }

    override fun createContext(): UiItemRenderer.Context = Context()

    private class Context : UiItemRenderer.Context {
        private val cache = ItemAtlasCache(GuiItemAtlas::computeTextureSizeFor, { size, slot ->
            GuiItemAtlas(Minecraft.getInstance().gameRenderer.featureRenderDispatcher(), size, slot)
        }, GuiItemAtlas::endFrame, UiContext::retire)

        override fun prepare(guiScale: Float, resourceGeneration: Long, identities: Set<Any>): UiItemRenderer.Slots {
            val slotSize = ceil(16f * guiScale).toInt().coerceAtLeast(16)
            val atlas = cache.prepare(slotSize, resourceGeneration, identities.size) { it.tryPrepareFor(identities) }
            val sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST)
            return UiItemRenderer.Slots { model ->
                val slot = try {
                    atlas.getOrUpdate((model as Model).state)
                } catch (failure: Throwable) {
                    RenderSystem.disableScissorForRenderTypeDraws()
                    throw failure
                }
                slot?.let { UiItemRenderer.Slot(it.textureView(), sampler, it.u0(), it.v0(), it.u1(), it.v1()) }
            }
        }

        override fun endFrame() = cache.endFrame()

        override fun close() = cache.close()
    }
}
