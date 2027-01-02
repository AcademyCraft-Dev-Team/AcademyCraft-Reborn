package org.academy.api.client.gui.text.record

import org.academy.api.client.render.gpu.Graphics.getSamplerCache
import org.academy.api.client.gui.text.model.GlyphKind
import org.academy.api.client.render.MsdfUniformData
import org.academy.api.client.render.Render
import org.academy.api.client.render.UniformPayload
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView
import org.joml.Vector4f

class GlyphBatchDrawCommand internal constructor(
    kind: GlyphKind,
    textureView: GpuTextureView,
    quads: List<GlyphQuad>,
    range: Float,
    thickness: Float,
    sampler: GpuSampler
) : GlyphRunDrawCommand(
    if (kind == GlyphKind.MSDF) Render.RenderPipelines.MSDF_TEXT else Render.RenderPipelines.BITMAP_TEXT,
    textureView,
    java.util.List.copyOf(quads),
    if (kind == GlyphKind.MSDF) listOf(
        UniformPayload(
            "MsdfUniforms",
            MsdfUniformData::class.java,
            MsdfUniformData(range, thickness, 0.0f, Vector4f(0f)),
            MsdfUniformData.UBO_SIZE
        )
    ) else emptyList(),
    sampler
) {
    constructor(
        kind: GlyphKind, textureView: GpuTextureView, quads: List<GlyphQuad>, range: Float, thickness: Float
    ) : this(
        kind, textureView, quads, range, thickness,
        getSamplerCache().getClampToEdge(if (kind == GlyphKind.MSDF) FilterMode.LINEAR else FilterMode.NEAREST)
    )
}
