package org.academy.api.client.gui.render

import org.academy.api.client.gui.GuiRenderTarget
import com.mojang.blaze3d.platform.Lighting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.world.item.ItemStack
import net.minecraft.util.Mth
import org.academy.AcademyCraft
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import kotlin.math.ceil
import kotlin.math.sqrt

internal class GuiItemAtlas(private val size: Int, private val slotSize: Int) : AutoCloseable {
    private val columns = size / slotSize
    private val allocator = ItemAtlasSlots<Any>(columns, columns)
    private var previous: Map<Any, SlotView> = emptyMap()
    private val target = GuiRenderTarget("UI items")

    data class SlotView(val textureView: GpuTextureView, val u0: Float, val v0: Float, val u1: Float, val v1: Float)

    fun tryPrepareFor(identities: Set<Any>) =
        allocator.hasSpaceForAll(identities) || allocator.reclaimSpaceFor(identities)

    fun render(items: Map<Any, ItemStack>): Map<Any, SlotView> {
        if (items.keys == previous.keys) return previous
        val slots = mutableMapOf<Any, SlotView>()
        val mc = Minecraft.getInstance()
        val buffers = mc.renderBuffers().bufferSource()
        target.render(size, size * 16f / slotSize) { atlas ->
            val view = Graphics.colorView(atlas)
            val unit = slotSize.toFloat() / size
            for ((key, stack) in items) {
                val index = allocator.getOrAllocate(key, true)?.index ?: continue
                val x = index % columns
                val y = index / columns
                try {
                    GuiGraphics(mc, buffers).renderItem(stack, x * 16, y * 16)
                    slots[key] = SlotView(view, x * unit, 1f - y * unit, (x + 1) * unit, 1f - (y + 1) * unit)
                } catch (exception: RuntimeException) {
                    AcademyCraft.getLogger().error("Failed to render item {}", stack, exception)
                    Lighting.setupFor3DItems()
                }
            }
        }
        previous = slots
        return slots
    }

    fun endFrame() {
        allocator.endFrame()
        previous = emptyMap()
    }

    override fun close() = target.close()

    companion object {
        fun suggestedSize(slot: Int, count: Int) = Mth.smallestEncompassingPowerOfTwo(
            ceil(sqrt((count + count / 2).toDouble())).toInt() * slot
        ).coerceAtLeast(512)
    }
}
