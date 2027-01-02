package org.academy.api.client.gui.render

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import com.mojang.renderpearl.api.commands.GpuFence
import com.mojang.renderpearl.api.commands.RenderPass
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.client.renderer.RenderPassLayouts
import org.academy.AcademyCraft
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.hasStableGeometry
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.frame.UiSampleWindow.Companion.timed
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.render.BatchProcessor.DrawBatch
import org.academy.api.client.gui.render.BatchProcessor.UboUploader
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.render.UniformBinding
import org.academy.api.client.thread.runOnRenderThread
import org.joml.Matrix4f
import java.lang.AutoCloseable
import java.util.*
import kotlin.math.max

class CommandExecutor internal constructor(
    private val initialCapacity: Long,
    private val createBuffer: (Long) -> GpuBuffer,
    private val createFence: () -> GpuFence,
    private val isolationLimit: Long = initialCapacity * 4
) : AutoCloseable {
    constructor() : this(
        INITIAL_CAPACITY,
        { size ->
            val usage = GpuBuffer.USAGE_VERTEX or GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_MAP_WRITE
            RenderSystem.getDevice().createBuffer({ "AC UI StreamingBuffer" }, usage, size)
        },
        { RenderSystem.getDevice().createCommandEncoder().createFence() }
    )

    private var globalBuffer: GpuBuffer? = null
    private var coverageDepth: GpuTextureView? = null
    private var writeOffset = 0L
    private val retained = ArrayList<Resident?>()
    private var cursor = 0
    private var retainGeometry = false

    private val activeRegions = ArrayDeque<FrameRegion>()
    private val retiredBuffers = ArrayDeque<RetiredBuffer>()
    private val isolatedBuffers = ArrayDeque<RetiredBuffer>()
    private var isolatedBytes = 0L

    internal data class Capacity(val current: Long, val inFlight: Long, val retired: Long, val isolated: Long)

    internal fun capacity() = Capacity(
        globalBuffer?.size() ?: 0L, activeRegions.sumOf { it.end - it.start },
        retiredBuffers.sumOf { it.buffer.size() }, isolatedBytes
    )

    internal fun beginFrame(mode: RenderMode) {
        retainGeometry = mode == RenderMode.NORMAL
        if (!retainGeometry) retained.clear()
        if (cursor < retained.size) retained.subList(cursor, retained.size).clear()
        cursor = 0
    }

    internal fun executePlan(
        batches: List<DrawBatch>,
        uploader: UboUploader,
        color: GpuTextureView,
        projectionUbo: GpuBufferSlice,
        dynamicTransformsUbo: GpuBuffer,
        viewport: RenderViewport
    ) = executePlan(batches, uploader) { calls ->
        submitRenderPass(calls, color, projectionUbo, dynamicTransformsUbo, viewport)
    }

    internal fun executePlan(batches: List<DrawBatch>, uploader: UboUploader, submit: (List<DrawCall>) -> Unit) {
        if (!retainGeometry) return execute(BatchProcessor.build(batches, uploader), submit)
        val pending = ArrayList<PendingBatch>()
        val hits = arrayOfNulls<Resident>(batches.size)
        val indices = IntArray(batches.size) { -1 }
        var firstRead = writeOffset
        fun build(index: Int) {
            val batch = BatchProcessor.buildBatch(batches[index], uploader) ?: return
            indices[index] = pending.size
            pending.add(batch)
        }
        try {
            timed(Stage.BATCH) {
                for (i in batches.indices) {
                    val entry = retained.getOrNull(cursor + i)
                    if (entry != null && entry.matches(batches[i])) {
                        hits[i] = entry
                        firstRead = minOf(firstRead, entry.offset)
                    } else build(i)
                }
                if (firstRead < writeOffset && pending.isNotEmpty() && !canAppend(pending)) {
                    for (i in hits.indices) if (hits[i] != null) {
                        hits[i] = null
                        build(i)
                    }
                    firstRead = writeOffset
                }
            }
            stream(pending, firstRead) { uploaded ->
                val calls = ArrayList<DrawCall>(batches.size)
                var reused = 0
                for (i in batches.indices) {
                    val hit = hits[i]
                    val batch = batches[i]
                    val call = if (hit != null) {
                        reused++
                        hit.bind(batch, uploader)
                    } else uploaded.getOrNull(indices[i])
                    if (call != null) calls.add(call)
                    val entry = hit ?: if (call != null && batch.ops.all { it.command.hasStableGeometry() }) Resident(
                        batch,
                        call
                    ) else null
                    if (cursor < retained.size) retained[cursor] = entry else retained.add(entry)
                    cursor++
                }
                UiSampleWindow.count("batches", calls.size)
                UiSampleWindow.count("residentBatches", reused)
                if (calls.isNotEmpty()) submit(calls)
            }
        } catch (failure: Throwable) {
            discardGeometry()
            throw failure
        } finally {
            pending.forEach(PendingBatch::close)
        }
    }

    private class Resident(batch: DrawBatch, call: DrawCall) {
        private val plannedBatch = batch
        private val inputs = batch.ops.map { Input(it.command, Matrix4f(it.pose.pose()), it.alphaMul) }

        private class Input(val command: DrawCommand, val matrix: Matrix4f, val alpha: Float)

        private val geometry = if (call.uniforms.isEmpty()) call else call.copy(uniforms = emptyList())
        val offset = geometry.vertexSlices.first().offset()

        fun matches(batch: DrawBatch): Boolean {
            if (batch === plannedBatch) return true
            return inputs.size == batch.ops.size && inputs.indices.all { i ->
                val op = batch.ops[i]
                val input = inputs[i]
                input.command === op.command && input.alpha == op.alphaMul && input.matrix == op.pose.pose()
            }
        }

        fun bind(batch: DrawBatch, uploader: UboUploader): DrawCall {
            val first = batch.ops.first()
            if (first.command.uniforms.isEmpty() && first.scissorRect == geometry.scissorArea) return geometry
            return geometry.copy(scissorArea = first.scissorRect, uniforms = BatchProcessor.bindings(batch, uploader))
        }
    }

    private fun discardGeometry() {
        retained.clear()
        cursor = 0
    }

    private fun canAppend(batches: List<PendingBatch>): Boolean {
        val end = allocateMeshOffsets(batches, writeOffset, null)
        return end <= checkNotNull(globalBuffer).size() && !isRegionConflicted(writeOffset, end)
    }

    fun execute(
        batches: List<PendingBatch>,
        color: GpuTextureView,
        projectionUbo: GpuBufferSlice,
        dynamicTransformsUbo: GpuBuffer,
        viewport: RenderViewport
    ) = execute(batches) { drawCalls ->
        submitRenderPass(drawCalls, color, projectionUbo, dynamicTransformsUbo, viewport)
    }

    internal fun execute(batches: List<PendingBatch>, submit: (List<DrawCall>) -> Unit) {
        try {
            stream(batches, writeOffset, submit)
        } finally {
            for (batch in batches) batch.close()
        }
    }

    private fun stream(batches: List<PendingBatch>, firstRead: Long, submit: (List<DrawCall>) -> Unit) {
        processRetiredBuffers()
        if (batches.isEmpty() && firstRead == writeOffset) return
        check(isolatedBytes < isolationLimit) { "UI streaming buffer isolation limit reached" }
        val allocation: AllocationResult
        val drawCalls: List<DrawCall>
        if (batches.isEmpty()) {
            cleanupActiveRegions()
            allocation = AllocationResult(firstRead, writeOffset, false)
            drawCalls = emptyList()
        } else {
            val offsets = mutableListOf<MeshOffsetInfo>()
            val upload = prepareBuffer(batches, offsets)
            if (upload.start < writeOffset) discardGeometry()
            val buffer = checkNotNull(globalBuffer)
            drawCalls = timed(Stage.UPLOAD) { uploadAndBuildDrawCalls(batches, offsets, upload, buffer) }
            UiSampleWindow.count("vertexUploadBytes", Math.toIntExact(upload.length))
            allocation = if (firstRead < upload.start) upload.copy(start = firstRead) else upload
        }
        timed(Stage.SUBMIT) {
            try {
                submit(drawCalls)
            } catch (failure: Throwable) {
                runCatching { recordFence(allocation) }.onFailure(failure::addSuppressed)
                throw failure
            }
            recordFence(allocation)
        }
    }

    fun pollRetiredResources() {
        processRetiredBuffers()
        cleanupActiveRegions()
    }

    internal fun pollAfterUpdate() = UiFrame.afterUpdate {
        runOnRenderThread { pollRetiredResources() }
    }

    private data class MeshOffsetInfo(
        val batchIndex: Int,
        val meshIndex: Int,
        val absoluteOffset: Long,
        val length: Long
    )

    private fun prepareBuffer(batches: List<PendingBatch>, offsets: MutableList<MeshOffsetInfo>): AllocationResult {
        var allocation = tryAllocate(batches, offsets)

        if (globalBuffer == null) {
            ensureCapacity(allocation.length)
            allocation = tryAllocate(batches, offsets)
        } else if (allocation.needsRotate) {
            retireCurrentBuffer()
            ensureCapacity(allocation.length)
            allocation = tryAllocate(batches, offsets)
            UiSampleWindow.count("bufferRotations", 1)
        }
        return allocation
    }

    private fun tryAllocate(batches: List<PendingBatch>, outOffsets: MutableList<MeshOffsetInfo>): AllocationResult {
        outOffsets.clear()
        var startPtr = writeOffset
        var endPtr = allocateMeshOffsets(batches, startPtr, outOffsets)
        val capacity = globalBuffer?.size() ?: Long.MAX_VALUE
        if (endPtr > capacity) {
            outOffsets.clear()
            startPtr = 0
            endPtr = allocateMeshOffsets(batches, startPtr, outOffsets)
        }
        return AllocationResult(startPtr, endPtr, endPtr > capacity || isRegionConflicted(startPtr, endPtr))
    }

    private fun allocateMeshOffsets(
        batches: List<PendingBatch>,
        startPtr: Long,
        outOffsets: MutableList<MeshOffsetInfo>?
    ): Long {
        var currentPtr = startPtr
        for (batchIdx in batches.indices) {
            val batch = batches[batchIdx]
            for (meshIdx in batch.meshDataList.indices) {
                val mesh = batch.meshDataList[meshIdx]
                val stride = if (meshIdx == 0) batch.vertexStride
                else requireNotNull(batch.pipeline.getVertexFormatBinding(batch.slotIndices[meshIdx])).vertexSize
                currentPtr = align(currentPtr, stride)
                val length = mesh.vertexBufferSlice().size().toLong()
                outOffsets?.add(MeshOffsetInfo(batchIdx, meshIdx, currentPtr, length))
                currentPtr += length
            }
        }
        return currentPtr
    }

    private fun uploadAndBuildDrawCalls(
        batches: List<PendingBatch>,
        offsets: List<MeshOffsetInfo>,
        allocation: AllocationResult,
        buffer: GpuBuffer
    ): List<DrawCall> {
        buffer.map(allocation.start, allocation.length, false, true).use { mapped ->
            val mappedBuffer = mapped.data()
            for ((batchIndex, meshIndex, absoluteOffset) in offsets) {
                val mesh = batches[batchIndex].meshDataList[meshIndex]
                mappedBuffer.position(Math.toIntExact(absoluteOffset - allocation.start))
                mappedBuffer.put(mesh.vertexBuffer())
            }
        }

        val drawCalls = mutableListOf<DrawCall>()
        var offsetIdx = 0
        for (batchIdx in batches.indices) {
            val batch = batches[batchIdx]
            val slices = mutableListOf<GpuBufferSlice>()
            val slotIndices = batch.slotIndices
            var indexCount = 0
            for (meshIdx in batch.meshDataList.indices) {
                val info = offsets[offsetIdx]
                slices.add(buffer.slice(info.absoluteOffset, info.length))
                if (batch.slotIndices[meshIdx] == 0) {
                    indexCount = batch.indexCount
                }
                offsetIdx++
            }
            drawCalls.add(
                DrawCall(
                    batch.pipeline,
                    batch.scissorArea,
                    batch.textures,
                    batch.uniforms,
                    slices,
                    slotIndices,
                    indexCount,
                    batch.instanceCount
                )
            )
        }
        return drawCalls
    }

    private fun coverageDepth(viewport: RenderViewport): GpuTextureView {
        val current = coverageDepth
        if (current != null && current.getWidth(0) == viewport.width && current.getHeight(0) == viewport.height) {
            return current
        }
        val device = RenderSystem.getDevice()
        val texture = device.createTexture(
            "UI coverage depth", GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.D32_FLOAT,
            viewport.width, viewport.height, 1, 1
        )
        val replacement = try {
            device.createTextureView(texture)
        } catch (failure: Throwable) {
            texture.close()
            throw failure
        }
        coverageDepth = replacement
        if (current != null) UiContext.retire { closeDepth(current) }
        return replacement
    }

    private fun closeDepth(view: GpuTextureView) {
        val texture = view.texture()
        texture.use { view.close() }
    }

    private fun submitRenderPass(
        drawCalls: List<DrawCall>,
        color: GpuTextureView,
        projectionUbo: GpuBufferSlice,
        dynamicTransformsUbo: GpuBuffer,
        viewport: RenderViewport
    ) {
        val sequentialIndexBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
        val indexBuffer = sequentialIndexBuffer.getBuffer(drawCalls.maxOf { it.indexCount })
        val indexType = sequentialIndexBuffer.type()

        val commandEncoder = RenderSystem.getDevice().createCommandEncoder()
        val pass = if (drawCalls.any { it.pipeline.depthStencilState != null }) {
            commandEncoder.createRenderPass(
                { "UIRender with coverage" }, RenderPassLayouts.COLOR_DEPTH, color, Optional.empty(), coverageDepth(viewport), OptionalDouble.of(0.0)
            )
        } else {
            commandEncoder.createRenderPass({ "UIRender" }, RenderPassLayouts.COLOR_ONLY, color, Optional.empty())
        }
        val onDraw = if (UiSampleWindow.active.isBound) UiSampleWindow.active.get().onDraw else null
        pass.use { renderPass ->
            renderPass.setIndexBuffer(indexBuffer, indexType)
            for (drawCall in drawCalls) {
                if (configureDrawCall(
                        renderPass,
                        drawCall,
                        projectionUbo,
                        dynamicTransformsUbo,
                        viewport
                    )
                ) {
                    renderPass.drawIndexed(
                        drawCall.indexCount,
                        drawCall.instanceCount,
                        0,
                        0,
                        0
                    )
                    onDraw?.invoke(drawCall)
                }
            }
        }
        UiSampleWindow.count("uiPasses", 1)
    }

    private fun configureDrawCall(
        renderPass: RenderPass,
        drawCall: DrawCall,
        projectionUbo: GpuBufferSlice,
        dynamicTransformsUbo: GpuBuffer,
        viewport: RenderViewport
    ): Boolean {
        renderPass.setPipeline(RenderSystem.getCompiledPipeline(drawCall.pipeline, renderPass.activeSubpass()))

        val bindings = drawCall.pipeline.vertexFormatBindings
        for (i in bindings.indices) {
            if (bindings[i] == null) {
                renderPass.setVertexBuffer(i, null)
            }
        }

        for (i in drawCall.vertexSlices.indices) {
            val slot = drawCall.slotIndices[i]
            renderPass.setVertexBuffer(slot, drawCall.vertexSlices[i])
        }

        val scissor = drawCall.scissorArea
        if (scissor != null) {
            val box = viewport.pixels(scissor)
            if (box.isEmpty) return false
            renderPass.enableScissor(box.left, viewport.height - box.bottom, box.width, box.height)
        } else {
            renderPass.disableScissor()
        }

        renderPass.setUniform("Projection", projectionUbo)
        renderPass.setUniform("DynamicTransforms", dynamicTransformsUbo)

        return bindResources(renderPass, drawCall)
    }

    private fun bindResources(renderPass: RenderPass, drawCall: DrawCall): Boolean {
        for (texture in drawCall.textures) {
            val value = texture.view
            if (value.isClosed) {
                logger.error("Sampler {} has been closed, skipping draw call.", texture.name)
                return false
            }
            renderPass.setUniform(texture.name, value, texture.sampler)
        }
        for (uniform in drawCall.uniforms) {
            val slice = uniform.slice
            if (slice.buffer().isClosed) {
                logger.error("Uniform {} has been closed, skipping draw call.", uniform.name)
                return false
            }
            renderPass.setUniform(uniform.name, slice)
        }
        return true
    }

    private fun recordFence(allocation: AllocationResult) {
        val fence = try {
            createFence()
        } catch (failure: Throwable) {
            val buffer = checkNotNull(globalBuffer)
            isolatedBuffers.add(RetiredBuffer(buffer, ArrayDeque(activeRegions)))
            isolatedBytes += buffer.size()
            discardGeometry()
            globalBuffer = null
            activeRegions.clear()
            writeOffset = 0L
            UiSampleWindow.count("bufferIsolations", 1)
            throw failure
        }
        activeRegions.addLast(FrameRegion(allocation.start, allocation.end, fence))
        writeOffset = allocation.end
    }

    private fun processRetiredBuffers() {
        fun poll(buffers: Deque<RetiredBuffer>, isolated: Boolean) {
            val iterator = buffers.iterator()
            while (iterator.hasNext()) {
                val retired = iterator.next()
                if (isolated && !retired.recoverFence(createFence)) continue
                retired.pollCompleted()
                if (!retired.isReady) continue
                iterator.remove()
                if (isolated) isolatedBytes -= retired.buffer.size()
                retired.buffer.close()
            }
        }
        poll(retiredBuffers, false)
        poll(isolatedBuffers, true)
    }

    private fun isRegionConflicted(start: Long, end: Long): Boolean {
        cleanupActiveRegions()
        for (region in activeRegions) if (region.intersects(start, end)) return true
        return false
    }

    private fun cleanupActiveRegions() {
        while (!activeRegions.isEmpty()) {
            val region = activeRegions.peekFirst()
            if (region.fence.awaitCompletion(0)) {
                activeRegions.removeFirst().fence.close()
            } else break
        }
    }

    private fun retireCurrentBuffer() {
        discardGeometry()
        if (globalBuffer != null) {
            retiredBuffers.add(RetiredBuffer(globalBuffer!!, ArrayDeque(activeRegions)))
            globalBuffer = null
            activeRegions.clear()
            writeOffset = 0L
        }
    }

    private fun ensureCapacity(requiredBytes: Long) {
        var newSize = max(initialCapacity, requiredBytes)
        if (!retiredBuffers.isEmpty()) {
            newSize = max(retiredBuffers.last.buffer.size(), newSize)
        }
        globalBuffer = createBuffer(newSize)
        writeOffset = 0L
    }

    override fun close() {
        discardGeometry()
        val failures = UiFailures()
        coverageDepth?.let { view -> failures.attempt { closeDepth(view) } }
        coverageDepth = null
        globalBuffer?.let { failures.attempt(it::close) }
        globalBuffer = null
        while (activeRegions.isNotEmpty()) failures.attempt(activeRegions.removeFirst().fence::close)
        while (retiredBuffers.isNotEmpty()) retiredBuffers.removeFirst().free(failures)
        while (isolatedBuffers.isNotEmpty()) isolatedBuffers.removeFirst().free(failures)
        isolatedBytes = 0L
        writeOffset = 0L
        failures.throwIfAny()
    }

    private data class FrameRegion(val start: Long, val end: Long, val fence: GpuFence) {
        fun intersects(otherStart: Long, otherEnd: Long): Boolean {
            return start < otherEnd && otherStart < end
        }
    }

    private data class RetiredBuffer(val buffer: GpuBuffer, val regions: Deque<FrameRegion>) {
        private var recovered = false

        fun recoverFence(create: () -> GpuFence): Boolean {
            if (recovered) return true
            val fence = try {
                create()
            } catch (_: Exception) {
                return false
            }
            regions.addLast(FrameRegion(0L, buffer.size(), fence))
            recovered = true
            return true
        }

        val isReady: Boolean
            get() = regions.isEmpty()

        fun pollCompleted() {
            while (regions.isNotEmpty()) {
                val region = regions.peekFirst()
                if (!region.fence.awaitCompletion(0)) break
                regions.removeFirst().fence.close()
            }
        }

        fun free(failures: UiFailures) {
            while (regions.isNotEmpty()) failures.attempt(regions.removeFirst().fence::close)
            failures.attempt(buffer::close)
        }
    }

    private data class AllocationResult(
        val start: Long,
        val end: Long,
        val needsRotate: Boolean
    ) {
        val length get() = end - start
    }

    internal data class DrawCall(
        val pipeline: RenderPipeline,
        val scissorArea: ScissorRect?,
        val textures: List<TextureBinding>,
        val uniforms: List<UniformBinding>,
        val vertexSlices: List<GpuBufferSlice>,
        val slotIndices: List<Int>,
        val indexCount: Int,
        val instanceCount: Int
    )

    companion object {
        private val logger = AcademyCraft.getLogger()
        private const val INITIAL_CAPACITY = 4L * 1024L * 1024L

        private fun align(offset: Long, alignment: Int): Long {
            return (offset + (alignment - 1)) / alignment * alignment
        }
    }
}
