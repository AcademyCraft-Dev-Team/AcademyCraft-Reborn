package org.academy.api.client.gui.render

import org.academy.api.client.gui.GuiRenderTarget
import com.mojang.blaze3d.platform.Lighting
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenCustomHashMap
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackLinkedSet
import org.academy.AcademyCraft
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import kotlin.math.ceil
import kotlin.math.sqrt

internal class GuiItemAtlas : AutoCloseable {
    private val target = GuiRenderTarget("UI items")

    data class SlotView(val textureView: GpuTextureView, val u0: Float, val v0: Float, val u1: Float, val v1: Float)

    fun render(stacks: List<ItemStack>, slotSize: Int): Map<ItemStack, SlotView> {
        val items = ItemStackLinkedSet.createTypeAndComponentsSet().apply { addAll(stacks) }
        val columns = ceil(sqrt(items.size.toDouble())).toInt()
        val size = slotSize * columns
        val slots = Object2ObjectOpenCustomHashMap<ItemStack, SlotView>(ItemStackLinkedSet.TYPE_AND_TAG)
        val mc = Minecraft.getInstance()
        val buffers = mc.renderBuffers().bufferSource()
        target.render(size, columns * 16f) { atlas ->
            val view = Graphics.colorView(atlas)
            val unit = 1f / columns
            for ((index, stack) in items.withIndex()) {
                val x = index % columns
                val y = index / columns
                try {
                    GuiGraphics(mc, buffers).renderItem(stack, x * 16, y * 16)
                    slots[stack] = SlotView(view, x * unit, 1f - y * unit, (x + 1) * unit, 1f - (y + 1) * unit)
                } catch (exception: RuntimeException) {
                    AcademyCraft.getLogger().error("Failed to render item {}", stack, exception)
                    Lighting.setupFor3DItems()
                }
            }
        }
        return slots
    }

    override fun close() = target.close()
}
