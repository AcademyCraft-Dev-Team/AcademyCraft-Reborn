package org.academy.api.client.gui.command

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.gui.render.GuiItemAtlas
import net.minecraft.world.item.ItemStack
import org.academy.api.client.gui.render.VertexWriter
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding

class ItemStackDrawCommand(
    val stack: ItemStack,
    val width: Float,
    val height: Float,
    val alpha: Float
) : DrawCommand(Render.RenderPipelines.IMAGE, emptyList(), emptyList()) {
    override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) {
        error("ItemStackDrawCommand must be resolved by UiContext before batching")
    }

    internal fun resolve(slot: GuiItemAtlas.SlotView, sampler: GpuSampler): DrawCommand {
        return ItemAtlasDrawCommand(
            slot,
            sampler,
            width,
            height,
            alpha
        )
    }

    private class ItemAtlasDrawCommand(
        slot: GuiItemAtlas.SlotView,
        sampler: GpuSampler,
        width: Float,
        height: Float,
        alpha: Float
    ) : PosTexColorRectDrawCommand(
        Render.RenderPipelines.IMAGE,
        width,
        height,
        slot.u0,
        slot.v0,
        slot.u1,
        slot.v1,
        1f,
        1f,
        1f,
        alpha,
        listOf(TextureBinding("Sampler0", slot.textureView, sampler)),
        emptyList()
    )
}
