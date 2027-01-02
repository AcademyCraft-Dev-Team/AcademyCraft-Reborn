package org.academy.api.client.gui.frame

import org.academy.api.common.util.ScopedBinding
import kotlin.math.ceil
import org.academy.api.client.gui.render.CommandExecutor
import org.academy.api.client.render.gpu.RenderPipeline

class UiSampleWindow(
    private val firstFrame: Long, private val frameCount: Int = 1200, private val traceDraws: Boolean = false
) {
    enum class Stage { INPUT, UPDATE, LAYOUT, RECORD, RESOLVE, BATCH, UPLOAD, SUBMIT }
    enum class Detail { MEASURE, WRAP, SHAPE, GLYPHS, BITMAP_RASTER, BITMAP_UPLOAD }

    data class Root(
        val surfaceId: String,
        val rootId: String,
        val rootGeneration: Long,
        val targetGeneration: Long,
        val resourceGeneration: Long,
        val extraction: Int = 0,
        val output: String = ""
    )

    data class Sample(
        val frameId: Long,
        val root: Root,
        val thread: Long,
        val nanos: Map<Stage, Long>,
        val counters: Map<String, Long>,
        val reason: String,
        val occurrences: List<DrawOccurrence>,
        val details: Map<Stage, Map<Detail, Long>>
    )

    class Recorder internal constructor(
        internal val trace: UiDrawTrace?,
        private val clock: () -> Long = System::nanoTime
    ) {
        internal val nanos = mutableMapOf<Stage, Long>()
        internal val details = mutableMapOf<Stage, MutableMap<Detail, Long>>()
        internal val counters = mutableMapOf<String, Long>()
        internal var onDraw: ((CommandExecutor.DrawCall) -> Unit)? = null
        internal var onBlit: ((RenderPipeline) -> Unit)? = null
        private var current: Stage? = null
        private var nested = 0L

        fun count(name: String, amount: Long = 1) {
            counters[name] = counters.getOrDefault(name, 0L) + amount
        }

        fun <T> measure(stage: Stage, action: () -> T): T = track(stage, null, action)

        internal fun <T> detail(detail: Detail, action: () -> T): T {
            val stage = current ?: return action()
            return track(stage, detail, action)
        }

        private fun <T> track(stage: Stage, detail: Detail?, action: () -> T): T {
            val parent = current
            current = stage
            val before = nested
            val start = clock()
            try {
                return action()
            } finally {
                val elapsed = clock() - start
                val exclusive = elapsed - (nested - before)
                nested = before + elapsed
                current = parent
                nanos[stage] = nanos.getOrDefault(stage, 0L) + exclusive
                if (detail != null) {
                    val times = details.getOrPut(stage) { mutableMapOf() }
                    times[detail] = times.getOrDefault(detail, 0L) + exclusive
                }
            }
        }
    }

    private val frames = List(frameCount) { mutableListOf<Sample>() }

    init {
        require(frameCount > 0)
    }

    fun record(frameId: Long, root: Root, skipReason: String = "", action: Recorder.() -> Unit = {}) {
        require(frameId >= firstFrame && frameId - firstFrame < frameCount)
        val thread = Thread.currentThread().threadId()
        val frame = frames[(frameId - firstFrame).toInt()]
        val recorder = Recorder(if (traceDraws) UiDrawTrace(frameId, root) else null)
        check(!active.isBound) { "Record each root in a separate interval" }
        ScopedBinding.where(active, recorder).run { recorder.action() }
        require(skipReason.isNotBlank() || recorder.nanos.isNotEmpty()) { "Missing timing for $root at $frameId" }
        val sample = Sample(
            frameId, root, thread, recorder.nanos.toMap(), recorder.counters.toMap(), skipReason,
            recorder.trace?.occurrences?.toList().orEmpty(), recorder.details.mapValues { it.value.toMap() }
        )
        synchronized(frame) {
            check(frame.none { it.root == root && it.thread == thread }) { "Duplicate $root at $frameId" }
            frame.add(sample)
        }
    }

    fun samples(): List<Sample> = buildList {
        frames.forEachIndexed { i, frame ->
            synchronized(frame) {
                check(frame.isNotEmpty()) { "Missing GUI frame ${firstFrame + i}" }
                addAll(frame)
            }
        }
    }

    fun percentiles(thread: Long): Map<Int, Long> {
        val grouped = samples().filter { it.thread == thread }.groupBy { it.frameId }
        check(grouped.size == frameCount) { "Missing samples for thread $thread" }
        val totals = grouped.values.mapNotNull { samples ->
            samples.filter { it.nanos.isNotEmpty() }.takeIf { it.isNotEmpty() }?.sumOf { it.nanos.values.sum() }
        }.sorted()
        if (totals.isEmpty()) return emptyMap()
        return listOf(50, 95, 99).associateWith { totals[ceil(it * totals.size / 100.0).toInt() - 1] }
    }

    companion object {
        internal val active = ScopedBinding.newInstance<Recorder>()

        @JvmStatic
        fun recordBlit(pipeline: RenderPipeline) {
            if (active.isBound) active.get().onBlit?.invoke(pipeline)
        }

        internal inline fun <T> timed(stage: Stage, crossinline action: () -> T): T =
            if (active.isBound) active.get().measure(stage) { action() } else action()

        internal inline fun <T> timed(detail: Detail, crossinline action: () -> T): T =
            if (active.isBound) active.get().detail(detail) { action() } else action()

        internal fun count(name: String, count: Int) {
            if (active.isBound) active.get().count(name, count.toLong())
        }
    }
}
