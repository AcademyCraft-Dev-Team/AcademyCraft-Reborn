package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.renderpearl.api.GpuFormat
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.*
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.render.post.BackdropBlurEngine
import org.academy.internal.client.gui.screen.AbilityDeveloperScreen.Cover
import org.academy.internal.client.gui.screen.AbilityDeveloperScreen.CoverHost
import java.nio.file.Files
import java.nio.file.Path

class CoverClientSmoke {
    private enum class Step(val radius: Float = 0f, val levels: Int = 0) {
        BASE, ONE(1f, 2), THREE(3f, 3), SEVEN(7f, 4), MAX(8f, 5), DOWN(3f, 3), END,
        SHOW, INTERRUPT(7f, 4), HALF(3.5f, 4), REMOVED,
        RED(7f, 4), TRANSPARENT(3f, 3), FIRST, SECOND, BOTH, FOREGROUND, UNCLIPPED(7f, 5), CLIPPED(
            7f,
            5
        ),
        SEED, KEEP(3f, 3), CLEAR;

        val scale get() = if (this == CLIPPED || this == UNCLIPPED) 1.25f else 2f
    }

    private class Scene(val mode: RenderMode) : UiContext() {
        private fun target(label: String) = TextureTarget("Cover-$mode-$label", W, H, GpuFormat.RGBA8_UNORM, null)
        val output = target("output")
        private val overlay = target("above")
        private val blur = BackdropBlurEngine()
        private val main = FrameLayoutWidget()
        private val root = FrameLayoutWidget().apply { addChild("main", main); dispatchAttached() }
        private var time = 0L
        private var rebuilds = 0
        private val host = CoverHost(root, main, { time }) { rebuilds++ }
        private val cover = Cover { host.dismiss() }
        private lateinit var step: Step

        init {
            renderMode = mode
        }

        fun draw(current: Step, cold: Boolean, recorder: UiSampleWindow.Recorder) {
            step = current
            when (step) {
                Step.SHOW -> {
                    host.show(cover); time = 150
                }

                Step.INTERRUPT -> {
                    check(host.dismiss()); time = 225
                }

                Step.HALF -> {
                    check(!host.dismiss(true)); time = 300
                }

                Step.REMOVED -> check(host.activeCover == null && main.isEnabled && rebuilds == 1)
                else -> Unit
            }
            if (step in Step.SHOW..Step.REMOVED) {
                check(cover.alpha == step.radius / 8 && cover.blur.blurRadius == step.radius)
                if (step != Step.REMOVED) check(host.activeCover === cover && !main.isEnabled)
            }
            val packet = checkNotNull(record(root, 0.0, 0.0, 0f, W / step.scale, H / step.scale, step.scale, W, H))
            val before = blur.capacity()
            check(submit(output, step != Step.KEEP, packet, blur) { overlay } == UploadResult.CONSUMED)
            recorder.count("capacity", blur.capacity().toLong())
            recorder.count("added", (blur.capacity() - before).toLong())
            val overlap = step == Step.BOTH || step == Step.FOREGROUND
            val extra = if (overlap && mode == RenderMode.REFERENCE) 1 else 0
            val next = if (step == Step.FOREGROUND) 1 else 0
            val levels = when (step) {
                Step.FIRST -> 4
                Step.SECOND -> 3
                Step.BOTH, Step.FOREGROUND -> 4 + extra * 3 + next * 3
                else -> step.levels
            }

            fun expect(name: String, value: Int) {
                check(
                    recorder.counters.getOrDefault(
                        name,
                        0L
                    ) == value.toLong()
                ) { "$mode $step $name=$value ${recorder.counters}" }
            }
            expect("backdropLevelsWritten", levels)
            expect("backdropCaptures", if (levels == 0) 0 else 1 + extra + next)
            expect("backdropFills", if (overlap) 2 + next else if (levels == 0) 0 else 1)
            expect("backdropCopies", if (overlap) 1 + extra else 0)
            expect("capacity", if (cold && step <= Step.MAX) step.levels else 5)
            expect(
                "added", if (!cold) 0 else when (step) {
                    Step.ONE -> 2
                    Step.THREE, Step.SEVEN, Step.MAX -> 1
                    else -> 0
                }
            )
        }

        override fun generateCommands(
            context: Canvas,
            rootWidget: WidgetContainer,
            mouseX: Double,
            mouseY: Double,
            partialTick: Float
        ) {
            with(context) {
                fun full(radius: Float) =
                    registerBlurRegion(BlurRegion(0f, 0f, root.width, root.height, radius, commandCounter))
                when (step) {
                    Step.KEEP, Step.CLEAR -> return full(3f)
                    Step.RED, Step.TRANSPARENT -> {
                        submit(
                            FillRectDrawCommand(
                                root.width,
                                root.height,
                                1f,
                                0f,
                                0f,
                                if (step == Step.RED) 128f / 255 else 0f
                            )
                        )
                        return full(step.radius)
                    }

                    else -> Unit
                }
                submit(FillRectDrawCommand(root.width / 2, root.height, 1f, 0f, 0f, 1f))
                when (step) {
                    in Step.SHOW..Step.REMOVED -> drawWidget(root)
                    in Step.FIRST..Step.FOREGROUND -> {
                        if (step != Step.SECOND) registerBlurRegion(BlurRegion(8f, 4f, 40f, 32f, 7f, commandCounter))
                        if (step != Step.FIRST) registerBlurRegion(BlurRegion(24f, 12f, 32f, 30f, 3f, commandCounter))
                        if (step == Step.FOREGROUND) {
                            submit(FillRectDrawCommand(30f, 24f, 0f, 1f, 0f, 1f))
                            full(3f)
                        }
                    }

                    Step.CLIPPED -> {
                        enableScissor(ScissorRect(32.25f, 13f, 32f, 32f))
                        registerBlurRegion(BlurRegion(-4f, -4f, 100f, 76f, 7f, commandCounter))
                        disableScissor()
                    }

                    else -> full(step.radius)
                }
            }
        }

        fun release() {
            root.dispatchDetached()
            close()
            UiContext.retire(blur::close)
            UiContext.retire(output::destroyBuffers)
            UiContext.retire(overlay::destroyBuffers)
        }
    }

    private val cycle = Step.entries.take(Step.END.ordinal + 1)
    private val steps = cycle + Step.entries
    private lateinit var scenes: List<Scene>
    private lateinit var samples: UiSampleWindow
    private val pixels = mutableMapOf<Pair<Int, RenderMode>, IntArray>()
    private var first = 0L

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        val mc = Minecraft.getInstance()
        if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
        if (!::scenes.isInitialized) {
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/cover"))
            first = UiFrame.currentFrameId
            samples = UiSampleWindow(first, steps.size)
            scenes = listOf(Scene(RenderMode.NORMAL), Scene(RenderMode.REFERENCE))
        }
        val index = (UiFrame.currentFrameId - first).toInt()
        check(index < 300) { "Cover timeout: ${pixels.size}" }
        if (index >= steps.size) {
            if (pixels.size != steps.size * scenes.size) return
            Files.newBufferedWriter(Path.of("cover.json")).use { Gson().toJson(samples.samples(), it) }
            verify()
            AcademyCraft.getLogger().info("UI_COVER_SMOKE_PASSED first={} readbacks={}", first, pixels.size)
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }
        val step = steps[index]
        for (scene in scenes) {
            val key = UiSampleWindow.Root("cover", scene.mode.name, 1, 0, 0, output = step.name)
            samples.record(UiFrame.currentFrameId, key) { scene.draw(step, index < cycle.size, this) }
            readUiPixels(scene.output, W, H) { image ->
                check(pixels.put(index to scene.mode, image.pixels) == null)
                if (scene.mode == RenderMode.NORMAL) image.writeToFile(Path.of("$index-$step.png"))
            }
        }
        if (index == steps.lastIndex) scenes.forEach(Scene::release)
    }

    private fun verify() {
        fun image(step: Step) = pixels.getValue(steps.indexOf(step) to RenderMode.NORMAL)
        fun compare(index: Int, expected: (Int, Int) -> Int) {
            val actual = pixels.getValue(index to RenderMode.NORMAL)
            for (i in actual.indices) {
                val value = expected(i % W, i / W)
                check(actual[i] == value) { "${steps[index]} (${i % W},${i / W}) ${value.toHexString()} != ${actual[i].toHexString()}" }
            }
        }
        for (index in steps.indices) {
            val reference = pixels.getValue(index to RenderMode.REFERENCE)
            compare(index) { x, y -> reference[y * W + x] }
            if (index in cycle.size until cycle.size * 2) compare(index) { x, y -> image(steps[index])[y * W + x] }
        }
        compare(steps.indexOf(Step.RED)) { _, _ -> 0x80800000.toInt() }
        for (step in listOf(Step.TRANSPARENT, Step.CLEAR)) compare(steps.indexOf(step)) { _, _ -> 0 }
        for ((step, other) in listOf(
            Step.SHOW to Step.BASE,
            Step.INTERRUPT to Step.SEVEN,
            Step.REMOVED to Step.BASE,
            Step.KEEP to Step.THREE
        )) {
            compare(steps.indexOf(step)) { x, y -> image(other)[y * W + x] }
        }
        compare(steps.indexOf(Step.BOTH)) { x, y ->
            val i = y * W + x
            val previous = image(Step.FIRST)[i]
            val filtered = image(Step.THREE)[i]
            when {
                x !in 48..111 || y !in 24..83 -> previous
                x in 49..110 && y in 25..82 -> filtered
                else -> {
                    val a = ((previous ushr 24) + (filtered ushr 24)) / 2
                    val actual = image(Step.BOTH)[i]
                    check((actual ushr 24) in a..a + 1) { "Feather ($x,$y) $a != ${actual ushr 24}" }
                    (actual ushr 24) * 0x01010000
                }
            }
        }
        compare(steps.indexOf(Step.CLIPPED)) { x, y ->
            image(if (x in 40..80 && y in 16..56) Step.UNCLIPPED else Step.BASE)[y * W + x]
        }
        check(image(Step.FOREGROUND)[48 * W + 60] shr 8 and 255 in 1..254)
        check(image(Step.SEVEN)[40 * W + 64] ushr 24 in 1..254)
    }

    private companion object {
        const val W = 128
        const val H = 96
    }
}
