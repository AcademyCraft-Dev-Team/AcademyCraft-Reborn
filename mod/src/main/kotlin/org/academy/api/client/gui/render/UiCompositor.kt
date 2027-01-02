package org.academy.api.client.gui.render

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.pipeline.BlendFunction
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTextureView
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.render.post.BackdropBlurEngine
import org.joml.Vector4f

object UiCompositor {
    internal val NEUTRAL_TINT = Vector4f(1f, 1f, 1f, 1f)

    internal data class Options(
        val reuseCapture: Boolean = true,
        val retainCapacity: Boolean = true,
        val directForeground: Boolean = true
    ) {
        companion object {
            val REFERENCE = Options(reuseCapture = false, directForeground = false)
        }
    }

    internal inline fun execute(
        segments: List<BatchProcessor.Segment>,
        clear: Boolean,
        draw: (List<BatchProcessor.DrawBatch>, Boolean) -> Boolean,
        backdrop: (List<BlurRegion>) -> Unit,
        viewport: RenderViewport = RenderViewport.UNBOUNDED,
        directForeground: Boolean = false,
        clearTarget: () -> Unit = {}
    ): Boolean {
        if (clear) clearTarget()
        var hasBackground = !clear
        var afterBackdrop = false
        for (segment in segments) {
            if (segment.batches.isNotEmpty()) {
                val overlay = afterBackdrop && (!directForeground || !canContinue(segment.batches))
                if (!draw(segment.batches, overlay)) return false
                hasBackground = true
            }
            if (hasBackground && segment.regions.isNotEmpty()) {
                val visible = visibleRegions(segment.regions, viewport)
                if (visible.isEmpty()) continue
                backdrop(visible)
                afterBackdrop = true
            }
        }
        return true
    }

    private fun canContinue(batches: List<BatchProcessor.DrawBatch>) = batches.all { batch ->
        val pipeline = batch.ops.first().command.pipeline
        val state = pipeline.colorTargetStates.singleOrNull() ?: return@all false
        pipeline.depthStencilState == null && state.writeMask() == ColorTargetState.WRITE_ALL &&
                when (state.blendFunction().orElse(null)) {
                    BlendFunction.TRANSLUCENT, BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA -> true
                    else -> false
                }
    }

    private fun visibleRegions(regions: List<BlurRegion>, viewport: RenderViewport) = regions.filter {
        it.radius > 0f && it.radius.isFinite() && !it.bounds.isEmpty && !it.writeBox(viewport).isEmpty
    }

    internal fun applyBlurRegions(
        target: GpuTextureView,
        regions: List<BlurRegion>,
        blur: BackdropBlurEngine,
        viewport: RenderViewport,
        guiScale: Float,
        options: Options
    ) {
        fun compose(source: GpuTextureView) {
            replayRegions(regions, options.reuseCapture, { radius ->
                blur.capture(source, radius, viewport, guiScale, options.retainCapacity)
                UiSampleWindow.count("backdropCaptures", if (blur.activeLevels() > 0) 1 else 0)
                UiSampleWindow.count("backdropLevelsWritten", blur.activeLevels())
            }, { region, first ->
                blur.fillRegion(target, region, viewport, NEUTRAL_TINT, first)
            })
        }
        if (options.reuseCapture || regions.size == 1) compose(target)
        else if (blur.withSnapshot(target, viewport, ::compose)) UiSampleWindow.count("backdropCopies", 1)
    }

    internal inline fun replayRegions(
        regions: List<BlurRegion>,
        reuseCapture: Boolean,
        capture: (Float) -> Unit,
        fill: (BlurRegion, Boolean) -> Boolean
    ) {
        if (regions.isEmpty()) return
        if (reuseCapture) capture(regions.maxOf { it.radius })
        var fills = 0
        for (region in regions) {
            if (!reuseCapture) capture(region.radius)
            if (fill(region, fills == 0)) fills++
        }
        UiSampleWindow.count("backdropFills", fills)
        UiSampleWindow.count("backdropCopies", (fills - 1).coerceAtLeast(0))
    }

    fun blitSource(target: GpuTextureView, source: GpuTextureView) {
        Render.runBlitPass(
            target, null, false, false,
            Render.RenderPipelines.BLIT_SCREEN_PREMULTIPLIED_ALPHA,
            Render.Buffers.getInstance().fsQuadVBNDC,
            listOf(
                TextureBinding(
                    "Sampler0", source,
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                )
            ),
            emptyList()
        )
    }
}
