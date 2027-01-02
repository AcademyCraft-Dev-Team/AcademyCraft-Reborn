package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.MeshData
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import net.minecraft.client.renderer.DynamicGpuDataStorage.DynamicGpuData
import org.academy.api.client.gui.command.ExpandableDrawCommand
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.command.hasStableGeometry
import org.academy.api.client.gui.frame.DrawSource
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.frame.UiSampleWindow.Companion.timed
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.text.record.GlyphBatchDrawCommand
import org.academy.api.client.gui.text.record.TextBlobRecord
import org.academy.api.client.render.Render.Buffers.getByteBufferBuilder
import org.academy.api.client.render.UniformBinding
import org.academy.api.client.render.UniformPayload

object BatchProcessor {
    private val defaultPlanningOptions = PlanningOptions()

    fun process(
        commands: List<SubmittedCommand>,
        uploader: UboUploader,
        mode: RenderMode = RenderMode.NORMAL,
        viewport: RenderViewport = RenderViewport.UNBOUNDED,
        options: PlanningOptions = PlanningOptions()
    ): List<PendingBatch> {
        val segments = prepare(commands, emptyList(), mode, viewport, options)
        return build(segments.single().batches, uploader)
    }

    internal class Segment(val batches: List<DrawBatch>, val regions: List<BlurRegion>)

    internal fun prepare(
        commands: List<SubmittedCommand>,
        regions: List<BlurRegion>,
        mode: RenderMode,
        viewport: RenderViewport,
        options: PlanningOptions,
        cache: PlanCache? = null
    ): List<Segment> {
        val reusable = cache != null && mode == RenderMode.NORMAL && options == defaultPlanningOptions &&
                commands.size <= PlanCache.LIMIT && regions.size <= PlanCache.LIMIT &&
                !(UiSampleWindow.active.isBound && UiSampleWindow.active.get().trace != null)
        if (reusable) {
            val hit = timed(Stage.BATCH) { cache.find(commands, regions, viewport) }
            if (hit != null) {
                UiSampleWindow.count("batchPlanCacheHits", 1)
                return hit
            }
        }
        val previous = if (reusable && regions.isEmpty()) cache.prefix else emptyList()
        cache?.clear()
        val stats = PlanningStats()
        val expanded = timed(Stage.RESOLVE) { expandCommands(commands, mode, viewport, stats) }
        val segments = timed(Stage.BATCH) {
            val bounded = reusable && expanded.size <= PlanCache.LIMIT && stats.knownExpansion
            val prefix = if (bounded) previous else emptyList()
            val result = split(expanded, regions) { ops, effects ->
                Segment(plan(ops, mode, viewport, options, stats, prefix), effects)
            }
            if (bounded) cache.store(commands, regions, viewport, expanded === commands, result, stats)
            result
        }
        UiSampleWindow.count("batchComparisons", stats.batches)
        UiSampleWindow.count("rectangleComparisons", stats.rectangles)
        UiSampleWindow.count("batchBudgetExhausted", stats.exhausted)
        UiSampleWindow.count("batchReorders", stats.reorders)
        UiSampleWindow.count("batchPlanChecks", stats.checks)
        UiSampleWindow.count("batchPlanEligibilityChecks", stats.eligibilityChecks)
        UiSampleWindow.count("batchPlanReused", stats.reused)
        UiSampleWindow.count("batchPlanBuilt", stats.built)
        return segments
    }

    internal class PlanCache {
        private var commands: List<SubmittedCommand>? = null
        private var regions: List<BlurRegion>? = null
        private var viewport: RenderViewport? = null
        private var segments: List<Segment>? = null
        var prefix: List<DrawBatch> = emptyList()
            private set

        fun clear() {
            commands = null
            regions = null
            viewport = null
            segments = null
            prefix = emptyList()
        }

        fun store(
            commands: List<SubmittedCommand>, regions: List<BlurRegion>, viewport: RenderViewport,
            unexpanded: Boolean, segments: List<Segment>, stats: PlanningStats
        ) {
            this.viewport = viewport
            if (unexpanded && commands.all { eligible(it, stats) }) {
                this.commands = commands
                this.regions = regions
                this.segments = segments
                if (regions.isEmpty() && commands.size > 1) prefix = segments.single().batches
                return
            }
            if (regions.isNotEmpty()) return
            val batches = segments.single().batches
            var end = stats.reused
            while (end < batches.size) {
                if (!batches[end].ops.all { eligible(it, stats) }) break
                end++
            }
            prefix = if (end == batches.size) batches else batches.take(end)
        }

        private fun eligible(op: SubmittedCommand, stats: PlanningStats): Boolean {
            stats.eligibilityChecks++
            return op.occurrence == null && op.command.hasStableGeometry()
        }

        fun find(
            commands: List<SubmittedCommand>, regions: List<BlurRegion>, viewport: RenderViewport
        ): List<Segment>? {
            val old = this.viewport ?: return null
            if (old.width != viewport.width || old.height != viewport.height ||
                old.logicalWidth != viewport.logicalWidth || old.logicalHeight != viewport.logicalHeight
            ) {
                clear()
                return null
            }
            return if (this.commands === commands && this.regions === regions) segments else null
        }

        companion object {
            const val LIMIT = 4096
        }
    }

    private inline fun split(
        commands: List<SubmittedCommand>,
        regions: List<BlurRegion>,
        segment: (List<SubmittedCommand>, List<BlurRegion>) -> Segment
    ): List<Segment> {
        if (regions.isEmpty()) return listOf(segment(commands, emptyList()))
        val sorted = regions.sortedBy { it.commandIndex }
        return buildList {
            var start = 0
            var i = 0
            while (i < sorted.size) {
                val index = sorted[i].commandIndex
                var end = start
                while (end < commands.size && commands[end].commandIndex < index) end++
                if (end > start) add(segment(commands.subList(start, end), emptyList()))
                val first = i
                while (i < sorted.size && sorted[i].commandIndex == index) i++
                add(segment(emptyList(), sorted.subList(first, i)))
                start = end
            }
            if (start < commands.size) add(segment(commands.subList(start, commands.size), emptyList()))
        }
    }

    internal fun build(batches: List<DrawBatch>, uploader: UboUploader): List<PendingBatch> {
        val result = ArrayList<PendingBatch>()
        try {
            timed(Stage.BATCH) {
                for (batch in batches) {
                    buildBatch(batch, uploader)?.let(result::add)
                }
            }
            UiSampleWindow.count("batches", result.size)
            return result
        } catch (failure: Throwable) {
            result.forEach { it.close() }
            throw failure
        }
    }

    internal fun plan(
        expanded: List<SubmittedCommand>,
        mode: RenderMode,
        viewport: RenderViewport,
        options: PlanningOptions = PlanningOptions(),
        stats: PlanningStats = PlanningStats(),
        prefix: List<DrawBatch> = emptyList()
    ): List<DrawBatch> {
        val batches = ArrayList<DrawBatch>()
        var start = 0
        for (batch in prefix) {
            if (start + batch.ops.size > expanded.size) break
            if (!batch.matches(expanded, start, stats)) break
            batches.add(batch)
            start += batch.ops.size
        }
        var reused = batches.size
        nextOp@ for (position in start until expanded.size) {
            val op = expanded[position]
            val clip = op.scissorRect
            if (clip != null && viewport.pixels(clip).isEmpty) continue
            if (mode == RenderMode.REFERENCE) {
                batches.add(DrawBatch(op, null))
                continue
            }
            val bounds = op.command.localBounds()?.let {
                ScissorRect.fromLocal(it.left, it.top, it.right, it.bottom, op.pose.pose())
            }
            if (clip != null && !viewport.mayDraw(clip, bounds)) continue
            var remaining = options.maxComparisons
            val reorder = options.allowReorder && op.command.allowsReorder() && bounds != null
            scan@ for (index in batches.lastIndex downTo 0) {
                if (batches.size - index > options.maxBatches) {
                    stats.exhausted++
                    break
                }
                val candidate = batches[index]
                stats.batches++
                val compatible = candidate.compatible(op)
                val ordered = compatible && candidate.allowsOverlap && op.command.allowsOverlapMerge()
                if (!ordered) {
                    if (!compatible && (!reorder || index == 0 || !candidate.allowsReorder)) break
                    if (bounds == null) break
                    for (prior in candidate.coverage) {
                        if (prior == null) break@scan
                        if (remaining == 0) {
                            stats.exhausted++
                            break@scan
                        }
                        remaining--
                        stats.rectangles++
                        if (prior.intersects(bounds)) break@scan
                    }
                }
                if (compatible) {
                    if (index < reused) {
                        batches[index] = candidate.copy()
                        reused--
                    }
                    batches[index].append(op, bounds)
                    if (index != batches.lastIndex) stats.reorders++
                    continue@nextOp
                }
            }
            batches.add(DrawBatch(op, bounds))
        }
        stats.reused += reused
        stats.built += batches.size - reused
        return batches
    }

    data class PlanningOptions(
        val allowReorder: Boolean = false,
        val maxComparisons: Int = 64,
        val maxBatches: Int = 8
    ) {
        init {
            require(maxComparisons >= 0)
            require(maxBatches > 0)
        }
    }

    internal class PlanningStats {
        var batches = 0
        var rectangles = 0
        var exhausted = 0
        var reorders = 0
        var checks = 0
        var eligibilityChecks = 0
        var reused = 0
        var built = 0
        var knownExpansion = true
    }

    internal class DrawBatch(first: SubmittedCommand, bounds: ScissorRect?) {
        val ops = arrayListOf(first)
        val coverage = arrayListOf(bounds)
        var allowsOverlap = first.command.allowsOverlapMerge()
            private set
        var allowsReorder = first.command.allowsReorder()
            private set

        fun matches(expanded: List<SubmittedCommand>, start: Int, stats: PlanningStats): Boolean {
            for (i in ops.indices) {
                stats.checks++
                val old = ops[i]
                val next = expanded[start + i]
                if (old === next) continue
                if (old.command !is GlyphBatchDrawCommand || old.command !== next.command || old.pose !== next.pose ||
                    old.scissorRect !== next.scissorRect || old.commandIndex != next.commandIndex ||
                    old.expansionIndex != next.expansionIndex || old.alphaMul != next.alphaMul || next.occurrence != null
                ) return false
            }
            return true
        }

        fun copy(): DrawBatch {
            val copy = DrawBatch(ops.first(), coverage.first())
            for (i in 1 until ops.size) copy.append(ops[i], coverage[i])
            return copy
        }

        fun append(op: SubmittedCommand, bounds: ScissorRect?) {
            ops.add(op)
            coverage.add(bounds)
            allowsOverlap = allowsOverlap && op.command.allowsOverlapMerge()
            allowsReorder = allowsReorder && op.command.allowsReorder()
        }

        fun compatible(op: SubmittedCommand): Boolean {
            val first = ops.first()
            val a = first.command
            val b = op.command
            if (first.scissorRect != op.scissorRect || a.pipeline !== b.pipeline || first.resourceKey != op.resourceKey ||
                a.uniforms != b.uniforms || a.textures != b.textures || a.isGeometryFixed() != b.isGeometryFixed()
            ) return false
            if (a.pipeline.vertexFormatBindings.count { it != null } > 1 &&
                (!a.isGeometryFixed() || a.javaClass != b.javaClass)
            ) return false
            return true
        }
    }

    internal fun expandCommands(
        commands: List<SubmittedCommand>, mode: RenderMode, viewport: RenderViewport = RenderViewport.UNBOUNDED,
        stats: PlanningStats = PlanningStats()
    ): List<SubmittedCommand> {
        if (commands.none { it.command is ExpandableDrawCommand || it.scissorRect?.isEmpty == true }) return commands
        val expanded = ArrayList<SubmittedCommand>(commands.size)
        for (op in commands) {
            if (mode == RenderMode.NORMAL && op.scissorRect?.let { viewport.pixels(it).isEmpty } == true) continue
            val command = op.command
            if (command is ExpandableDrawCommand) {
                if (command !is TextBlobRecord) stats.knownExpansion = false
                command.expand(op.pose, op.alphaMul, viewport.guiScale).forEachIndexed { index, part ->
                    expanded.add(op.copy(command = part, expansionIndex = index))
                }
            } else {
                expanded.add(op)
            }
        }
        return expanded
    }

    internal fun bindings(batch: DrawBatch, uploader: UboUploader) =
        batch.ops.first().command.uniforms.map { UniformBinding(it.name, timed(Stage.UPLOAD) { uploader.upload(it) }) }

    internal fun buildBatch(batch: DrawBatch, uploader: UboUploader): PendingBatch? {
        val ops = batch.ops
        val first = ops.first().command
        val pipeline = first.pipeline
        val slots =
            pipeline.vertexFormatBindings.mapIndexedNotNull { index, format -> if (format != null) index else null }
        val instanced = slots.size > 1 && first.isGeometryFixed()
        val buffer = getByteBufferBuilder()
        val meshes = ArrayList<MeshData>(slots.size)
        var transferred = false
        try {
            for ((index, slot) in slots.withIndex()) {
                val format = requireNotNull(pipeline.getVertexFormatBinding(slot))
                val writer = MeshBuilder(buffer, pipeline.primitiveTopology, format)
                for (op in ops) {
                    if (index == 0) {
                        op.command.generateVertices(writer, op.pose, op.alphaMul)
                        if (instanced) break
                    } else {
                        op.command.appendInstances(slot, writer, op.pose, op.alphaMul)
                    }
                }
                meshes.add(writer.build() ?: return null)
                UiSampleWindow.count("meshesBuilt", 1)
            }
            val geometry = meshes.firstOrNull()?.drawState() ?: return null
            val instances =
                if (instanced) ops.sumOf { it.command.instanceCount(it.pose, it.alphaMul).coerceAtLeast(0) } else 1
            val bindings = bindings(batch, uploader)
            val sources = if (ops.first().occurrence == null) emptyList() else ops.mapNotNull { op ->
                op.occurrence?.let { DrawSource(it, op.commandIndex, op.expansionIndex) }
            }
            val batch = PendingBatch(
                meshes, slots, pipeline, ops.first().scissorRect, first.textures, bindings,
                geometry.indexCount(), requireNotNull(pipeline.getVertexFormatBinding(slots.first())).vertexSize, instances, sources
            )
            transferred = true
            return batch
        } finally {
            if (!transferred) {
                buffer.build()?.close()
                meshes.forEach { it.close() }
                UiSampleWindow.count("meshesReleased", meshes.size)
            }
        }
    }

    interface UboUploader {
        fun <T : DynamicGpuData> upload(payload: UniformPayload<T>): GpuBufferSlice
    }
}
