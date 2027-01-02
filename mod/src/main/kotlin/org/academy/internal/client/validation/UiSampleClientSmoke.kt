package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.renderpearl.api.GpuFormat
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.render.RenderMode
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.screen.ScreenFrames
import org.academy.api.client.gui.text.glyph.bitmap.GlyphStrikeCache
import java.nio.file.Files
import java.nio.file.Path

class UiSampleClientSmoke(private val scenario: String) {
    private val trials = if (scenario != "sample") listOf("noise-a", "noise-b") +
            (1..5).flatMap { listOf("base-$it", "cache-$it") } else listOf("sample")
    private var trial = 0
    private val name get() = trials[trial]
    private val cached get() = scenario == "sample" || name.startsWith("cache-")
    private val mc = Minecraft.getInstance()
    private lateinit var roots: List<SampleRoot>
    private var first = -1L
    private var elapsed = 0
    private var index = 0

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!mc.isGameLoadFinished) return
        check(++elapsed < WARMUP + COUNT + 600) { "Sample timeout: $name $index" }
        if (mc.gui.overlay() != null) return
        if (!::roots.isInitialized) {
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/$scenario"))
            roots = if (scenario == "scroll") listOf(SampleRoot(MixedTrace()), SampleRoot(ChoicesTrace()))
            else listOf(SampleRoot(WheelTrace()))
            return
        }
        val frame = UiFrame.currentFrameId
        if (first < 0) {
            if (roots.any { !it.scene.ready }) return
            first = frame
            for (root in roots) root.begin()
        }
        if (index == WARMUP + COUNT) {
            if (roots.all { it.complete }) finish()
            return
        }
        check(frame == first + index) { "Expected frame ${first + index}, got $frame" }
        if (index % 100 == 50) mc.framerateLimitTracker.onInputReceived()
        for (root in roots) root.sample(frame)
        index++
    }

    private fun finish() {
        for (root in roots) root.verify()
        GlyphStrikeCache.emptyStrikes.clear()
        if (++trial < trials.size) {
            first = -1L
            elapsed = 0
            index = 0
            return
        }
        roots.forEach(SampleRoot::close)
        AcademyCraft.getLogger().info("UI_SAMPLE_PASSED trials={} roots={} frames={}", trials.size, roots.size, COUNT)
        NeoForge.EVENT_BUS.unregister(this)
        mc.stop()
    }

    private inner class SampleRoot(val scene: SampleTrace) : AutoCloseable {
        private val key = UiSampleWindow.Root("sample", scene.id, 1, 0, 0, output = "1920x1080@2")
        private val context = UiContext()
        private val target = TextureTarget(scene.id, 1920, 1080, GpuFormat.RGBA8_UNORM, null)
        private val baseline = mutableMapOf<Int, IntArray>()
        private val captures = mutableMapOf<Int, IntArray>()
        private var counts: List<Map<String, Long>>? = null
        private lateinit var window: UiSampleWindow
        private lateinit var frames: ScreenFrames
        private val prefix get() = if (scenario == "scroll") "${scene.id}-$name" else name
        val complete get() = captures.size == 3

        fun begin() {
            captures.clear()
            if (scenario != "sample") context.cacheEmptyGlyphs = cached
            frames = ScreenFrames()
            window = UiSampleWindow(first + WARMUP, COUNT)
        }

        fun sample(frame: Long) {
            if (index == WARMUP) {
                check(captures.size == 2) { "Warmup readbacks still pending for $prefix" }
                frames = ScreenFrames()
            }
            val phase = index % 100
            if (index < WARMUP) {
                scene.input(phase)
                draw()
            } else window.record(frame, key) {
                if (phase >= 50) measure(Stage.INPUT) { scene.input(phase) }
                draw()
                count("offsetMilliPx", (scene.offset * 1000).toLong())
                val snapshot = frames.snapshot()
                count("publishedTotal", snapshot.published.toLong())
                count("consumedTotal", snapshot.consumed.toLong())
                check(counters["meshesBuilt"] == counters["meshesReleased"]) { "$frame: $counters" }
                scene.verify(counters)
            }
            check(scene.offset == scene.expected(phase)) { "$prefix $frame: ${scene.offset} != ${scene.expected(phase)}" }
            val n = if (index < WARMUP) index + 1 else index - WARMUP + 1
            check(frames.snapshot() == UiFrameAccounting.Snapshot(n, n, 0, 0, 0, 0)) { "$frame: ${frames.snapshot()}" }
            if (index == 100 || index == 174 || index == WARMUP + COUNT - 1) capture(index)
        }

        private fun record(ctx: UiContext) = checkNotNull(
            ctx.record(
                scene.tree, 0.0, 0.0, 0f, 960f, 540f, 2f, target.width, target.height,
                surfaceId = key.surfaceId, rootId = key.rootId
            )
        )

        private fun draw() {
            val packet = record(context)
            check(
                packet.rootGeneration == key.rootGeneration && packet.targetGeneration == key.targetGeneration &&
                        packet.resourceGeneration == key.resourceGeneration
            )
            frames.publish(packet)
            check(frames.reference(packet) { true })
            frames.submit { context.submit(target, true, it) }
            frames.finishFrame()
        }

        private fun capture(step: Int) {
            val file = if (scenario == "sample") "wheel" else prefix
            readUiPixels(target, scene.width, scene.height) { image ->
                check(captures.put(step, image.pixels) == null)
                image.writeToFile(Path.of("$file-$step.png"))
            }
            if (scenario != "scroll" || trial != 0 || step >= WARMUP) return
            val reference = UiContext().apply { renderMode = RenderMode.REFERENCE }
            try {
                check(reference.submit(target, true, record(reference)) == UploadResult.CONSUMED)
                readUiPixels(target, scene.width, scene.height) { image ->
                    baseline[step] = image.pixels
                    image.writeToFile(Path.of("${scene.id}-reference-$step.png"))
                }
            } finally {
                reference.close()
            }
        }

        fun verify() {
            val still = captures.getValue(100)
            check(still.any { it ushr 24 > 128 } && !still.contentEquals(captures.getValue(174)))
            check(still.contentEquals(captures.getValue(WARMUP + COUNT - 1)))
            if (scenario == "scroll") check(baseline.size == 2)
            for ((step, pixels) in captures) {
                val expected = baseline.getOrPut(if (step == 174) 174 else 100) { pixels }
                val diff = pixels.indices.firstOrNull { pixels[it] != expected[it] }
                if (diff != null) error("$prefix-$step: pixel ${diff % scene.width},${diff / scene.width}")
            }
            val samples = window.samples()
            val thread = Thread.currentThread().threadId()
            check(samples.size == COUNT)
            val work = samples.mapIndexed { i, sample ->
                check(sample.frameId == first + WARMUP + i && sample.thread == thread && sample.root == key)
                check(sample.nanos.keys.containsAll(requiredStages)) { "${sample.frameId}: ${sample.nanos}" }
                check((Stage.INPUT in sample.nanos) == (i % 100 >= 50))
                val counters = sample.counters
                val rebuilt = counters.getValue("batches") - counters.getValue("residentBatches")
                if (rebuilt == 0L) {
                    check("meshesBuilt" !in counters && "vertexUploadBytes" !in counters)
                } else {
                    check(rebuilt > 0 && counters.getValue("meshesBuilt") >= rebuilt)
                    check(Stage.UPLOAD in sample.nanos && counters.getValue("vertexUploadBytes") > 0)
                }
                val misses = counters.getOrDefault("bitmapRequests", 0L) - counters.getOrDefault("bitmapHits", 0L)
                val explained =
                    counters.getOrDefault("bitmapEmptyRasters", 0L) + counters.getOrDefault("bitmapUploads", 0L) +
                            counters.getOrDefault("bitmapEmptyHits", 0L)
                check(misses == explained) { "${sample.frameId}: $misses bitmap misses, $explained explained" }
                val actual = counters - physicalWork
                counts?.get(i)?.let { check(it == actual) { "$prefix frame $i: $it != $actual" } }
                actual
            }
            if (counts == null) counts = work
            val percentiles = window.percentiles(thread)
            val entries = GlyphStrikeCache.emptyStrikes.size
            val hits = samples.sumOf { it.counters.getOrDefault("bitmapEmptyHits", 0L) }
            val rasters = samples.sumOf { it.counters.getOrDefault("bitmapEmptyRasters", 0L) }
            check(cached == (entries > 0) && cached == (hits > 0) && cached == (rasters == 0L)) { "$prefix: $entries $hits $rasters" }
            val result = mapOf(
                "warmup" to WARMUP, "frames" to frames.snapshot(), "cpuNanos" to percentiles,
                "emptyEntries" to entries, "emptyHits" to hits, "emptyRasters" to rasters, "samples" to samples
            )
            Files.newBufferedWriter(Path.of("$prefix.json")).use { Gson().toJson(result, it) }
            AcademyCraft.getLogger().info(
                "UI_SAMPLE_TRIAL {} cpuNanos={} entries={} hits={} rasters={}",
                prefix, percentiles, entries, hits, rasters
            )
        }

        override fun close() {
            scene.close()
            context.close()
            UiContext.retire(target::destroyBuffers)
        }
    }

    private companion object {
        const val WARMUP = 300
        const val COUNT = 1200
        val physicalWork = setOf(
            "bitmapEmptyRasters", "bitmapEmptyHits", "vertexUploadBytes", "residentBatches",
            "meshesBuilt", "meshesReleased", "bufferRotations"
        )
        val requiredStages = setOf(Stage.RECORD, Stage.RESOLVE, Stage.BATCH, Stage.SUBMIT)
    }
}
