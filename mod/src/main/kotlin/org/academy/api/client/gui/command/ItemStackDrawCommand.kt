package org.academy.api.client.gui.command

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.AcademyCraft
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.environment.UiItemRenderer
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.VertexWriter
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding

class ItemStackDrawCommand private constructor(
    private val host: UiEnvironment,
    private val renderer: UiItemRenderer,
    internal val model: UiItemRenderer.Model,
    val width: Float,
    val height: Float,
    val alpha: Float
) : DrawCommand(Render.RenderPipelines.IMAGE_PREMULTIPLIED_ALPHA, emptyList(), emptyList()) {
    override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) {
        error("ItemStackDrawCommand must be resolved by UiContext before batching")
    }

    internal fun belongsTo(host: UiEnvironment, renderer: UiItemRenderer?) =
        this.host === host && this.renderer === renderer

    internal fun resolve(slot: UiItemRenderer.Slot): DrawCommand = ItemAtlasDrawCommand(slot, width, height, alpha)

    private class ItemAtlasDrawCommand(
        slot: UiItemRenderer.Slot,
        width: Float,
        height: Float,
        alpha: Float
    ) : PosTexColorRectDrawCommand(
        Render.RenderPipelines.IMAGE_PREMULTIPLIED_ALPHA,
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
        listOf(TextureBinding("Sampler0", slot.view, slot.sampler)),
        emptyList()
    ) {
        override val premultiplied = true
    }

    companion object {
        private val logger = AcademyCraft.getLogger()

        fun extract(source: UiItemRenderer.Source, width: Float, height: Float, alpha: Float): ItemStackDrawCommand? {
            val host = UiEnvironment.get()
            val renderer = host.itemRenderer ?: return null
            UiSampleWindow.count("itemModelRequests", 1)
            val model = try {
                renderer.extract(source)
            } catch (failure: Exception) {
                logger.error("Failed to resolve UI item model", failure)
                return null
            } ?: return null
            return ItemStackDrawCommand(host, renderer, model, width, height, alpha)
        }
    }
}
