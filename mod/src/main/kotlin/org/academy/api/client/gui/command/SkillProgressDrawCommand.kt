package org.academy.api.client.gui.command

import org.academy.api.client.render.Render
import org.academy.api.client.render.SkillProgressUniforms
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.render.UniformPayload
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import org.academy.api.client.render.gpu.RenderPipeline

class SkillProgressDrawCommand : PosTexColorRectDrawCommand {
    @JvmOverloads
    constructor(
        outlineTexture: GpuTextureView,
        maskTexture: GpuTextureView,
        width: Float,
        height: Float,
        progress: Float,
        alpha: Float,
        pipeline: RenderPipeline = Render.RenderPipelines.SKILL_PROGRESS
    ) : super(
        pipeline,
        width, height,
        0f, 0f, 1f, 1f,
        1f, 1f, 1f, alpha,
        listOf(
            TextureBinding("Sampler0", outlineTexture, SAMPLER),
            TextureBinding("Sampler1", maskTexture, SAMPLER)
        ),
        listOf(
            UniformPayload(
                "SkillProgress",
                SkillProgressUniforms::class.java,
                SkillProgressUniforms(progress),
                SkillProgressUniforms.UBO_SIZE
            )
        )
    )

    companion object {
        val SAMPLER = Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
    }
}
