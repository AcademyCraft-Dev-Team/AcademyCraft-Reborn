package org.academy.api.client.render.gpu

import org.academy.api.common.util.ScopedBinding
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

internal class PreviewDevice : GpuDevice() {
    var failure: Throwable = IllegalStateException("compile")
    var attempts = 0

    override fun compilePipeline(
        pipeline: RenderPipeline, source: ShaderSource, executor: Executor
    ): CompletableFuture<PendingPipeline> {
        attempts++
        throw failure
    }

    fun runWithDevice(action: () -> Unit) = ScopedBinding.where(Graphics.ACTIVE_DEVICE, this).run(action)
}
