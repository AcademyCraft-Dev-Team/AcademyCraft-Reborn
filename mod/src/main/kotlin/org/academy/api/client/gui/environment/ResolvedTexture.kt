package org.academy.api.client.gui.environment

import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView

/** 已解析的可绑定贴图：[Identifier] 对应的 GPU 视图与采样器。 */
data class ResolvedTexture(
    val view: GpuTextureView,
    val sampler: GpuSampler,
)
