package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.resource.RenderTargetDescriptor
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.commands.GpuQueryPool
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.state.gui.GuiRenderState
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.RenderGuiEvent
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.AcademyCraftClient
import org.academy.api.client.ability.ClientAddonHooks
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.hud.HudLayer
import org.academy.api.client.hud.HudLayers
import org.academy.api.client.hud.HudPlacement
import org.academy.api.client.hud.terminal.TerminalConfig
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.input.MouseMoveEvent
import org.academy.api.client.render.Render.RenderPipelines
import org.academy.internal.client.hud.HudManager
import org.joml.Vector4f
import java.nio.file.Files
import java.nio.file.Path
import java.util.*
import kotlin.math.roundToLong

class HudClientSmoke {
    private enum class Step(val open: Boolean = false, val hidden: Boolean = false, val radius: Float = 20f) {
        CLOSED, OPEN(true), MOVE(true), HIDDEN(true, true), SHARP_HIDDEN(true, true, 0f),
        SHARP(true, false, 0f), RETURN(true), CLOSE_HIDDEN(hidden = true), RESTORE, DRAIN, END;

        val capture get() = this <= RESTORE
    }

    private class Marker : ClientAddonHooks.AddonHudOverlay, AutoCloseable {
        private val ui = UiContext()
        private val tree = FrameLayoutWidget().apply {
            fill(0xffff00ff.toInt()) {
                lp {
                    size(12f, 12f)
                }
            }

            dispatchAttached()
        }
        var recorded = -1L
        var submitted = -1L

        override fun id() = "hud_smoke"
        override fun root() = tree
        override fun initMain() = Unit
        override fun rebuildLayout() = Unit

        override fun perform(mouseX: Double, mouseY: Double, deltaPartialTick: Float) {
            check(recorded != UiFrame.currentFrameId)
            recorded = UiFrame.currentFrameId
            ui.perform(tree, mouseX, mouseY, deltaPartialTick)
        }

        override fun render(target: RenderTarget) {
            check(submitted != recorded && recorded == UiFrame.currentFrameId)
            submitted = recorded
            ui.upload(target, false)
        }

        override fun close() {
            HudLayers.unregister(this)
            tree.dispatchDetached()
            ui.close()
        }
    }

    private class WidgetMarker : HudLayer {
        private val tree = FrameLayoutWidget().apply {
            fill(0xff00ff00.toInt()) {
                lp {
                    size(12f, 12f)
                    marginLeft = 16f
                }
            }
        }

        override fun id() = "widget_smoke"
        override fun root() = tree
    }

    private data class Sample(
        val frame: Long,
        val round: Int,
        val step: Step,
        val colorOnly: Boolean,
        val layers: List<String>,
        val cpuNanos: Map<String, Long>,
        val stages: Map<UiSampleWindow.Stage, Long>,
        val counts: Map<String, Long>,
        val passes: List<String>,
        val borrows: List<Int>,
        val releases: List<Int>,
        val peakBytes: Long,
        val distinctBytes: Long,
        val clears: Map<String, Int>,
        val frames: UiFrameAccounting.Snapshot,
        var deviceNanos: Long? = null
    )

    private val mc = Minecraft.getInstance()
    private val logger = AcademyCraft.getLogger()
    private val config get() = AcademyCraftClient.Config.INSTANCE.getConfig<TerminalConfig>(TerminalHud.CONFIG_KEY)
    private val samples = mutableListOf<Sample>()
    private val reference = mutableMapOf<Step, IntArray>()
    private lateinit var queries: GpuQueryPool
    private lateinit var snapshot: TextureTarget
    private lateinit var marker: Marker
    private val widget = WidgetMarker()
    private lateinit var probe: FrameProbe
    private var originalRadius = 0f
    private var loading = false
    private var ticks = 0
    private var warmup = 0
    private var activeFrames = 0
    private var readbacks = 0
    private var first = 0L

    @SubscribeEvent
    fun tick(@Suppress("unused") event: ClientTickEvent.Post) {
        check(++ticks < 12000) { "HUD timeout: ${samples.size} frames, $readbacks readbacks" }
        if (!loading) loading = mc.startSmokeWorld("hud")
    }

    @SubscribeEvent
    fun isolateHud(event: RenderGuiEvent.Pre) {
        if (HudManager.probe != null) event.isCanceled = true
    }

    private fun composite() {
        val sample = probe.finish()
        samples.add(sample)
        if (sample.round < CAPTURE_ROUNDS && sample.step.capture) {
            snapshot.readMainSnapshot(W, H) { image ->
                val step = sample.step
                image.writeToFile(Path.of("${sample.round}-$step.png"))
                val markerColor = if (step.hidden) 0xff000000 else 0xffff00ff
                check(image.getPixel(10, 10) == markerColor.toInt()) { "HUD marker at $step" }
                val widgetColor = if (step.hidden) 0xff000000 else 0xff00ff00
                check(image.getPixel(42, 10) == widgetColor.toInt()) { "Widget marker at $step" }
                if (step.open) {
                    val pixels = image.pixels
                    if (sample.round == 0) check(reference.put(step, pixels) == null)
                    else check(
                        reference.getValue(step).contentEquals(pixels)
                    ) { "Terminal pixels at $step round ${sample.round}" }
                }
                readbacks++
            }
        }
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!loading || mc.level == null || mc.player == null || mc.gui.overlay() != null) return
        if (mc.gui.screen() != null && !TerminalHud.isActive) return
        if (++warmup < 60) return
        if (!::queries.isInitialized) {
            check(!mc.gui.hud.isHidden && !TerminalHud.isActive && mc.window.guiScale == 2)
            val device = RenderSystem.getDevice()
            val info = device.deviceInfo
            logger.info(
                "UI_HUD {} {} {}x{} @{} period={} vsync={} fps={}", info.name(), info.backendName(),
                mc.window.width, mc.window.height, mc.window.guiScale, info.timestampPeriod(),
                mc.options.enableVsync().get(), mc.options.framerateLimit().get()
            )
            snapshot = TextureTarget("HUD smoke snapshot", W, H, GpuFormat.RGBA8_UNORM, null)
            queries = device.createTimestampQueryPool(2 * ROUNDS * Step.entries.size)
            originalRadius = config.blurRadius
            marker = Marker()
            ClientAddonHooks.registerHudOverlay(marker)
            HudLayers.register(widget)
            first = UiFrame.currentFrameId + 1
        } else if (HudManager.probe != null) {
            composite()
            check(samples.lastOrNull()?.frame == UiFrame.currentFrameId)
        }
        val index = samples.size
        if (index == ROUNDS * Step.entries.size) {
            HudManager.probe = null
            HudManager.terminalRecorder = null
            if (readbacks == CAPTURE_ROUNDS * Step.entries.count { it.capture } && collectTimes()) finish()
            return
        }
        val step = Step.entries[index % Step.entries.size]
        val round = index / Step.entries.size
        config.blurRadius = step.radius
        if (mc.gui.hud.isHidden != step.hidden) mc.gui.hud.toggle()
        val terminal = TerminalHud.INSTANCE
        if (TerminalHud.isActive != step.open) terminal.toggleActive()
        if (step.open) {
            activeFrames++
            UiFrame.postAtFrameStart {
                val moved = step != Step.OPEN && step != Step.RETURN
                terminal.onMouseMove(
                    MouseMoveEvent(
                        mc.window.screenWidth * (if (moved) 0.625 else 0.5),
                        mc.window.screenHeight * (if (moved) 0.4 else 0.5)
                    )
                )
            }
        }
        probe = FrameProbe(index, round, step)
        HudManager.terminalRecorder = probe.recorder
        HudManager.probe = probe
    }

    private inner class FrameProbe(val index: Int, val round: Int, val step: Step) : HudManager.Probe {
        override val depthForContent = round % 2 == 0
        private val layers = mutableListOf<String>()
        private val times = mutableMapOf<String, Long>()
        private var start = 0L
        private val draws = mutableListOf<RenderPipeline>()
        private val passes = mutableListOf<RenderPipeline>()
        val recorder = UiSampleWindow.Recorder(null).apply {
            onDraw = { draws.add(it.pipeline) }
            onBlit = { passes.add(it) }
        }
        private val ids = IdentityHashMap<RenderTarget, Int>()
        private val held = IdentityHashMap<RenderTarget, Long>()
        private val borrows = mutableListOf<Int>()
        private val releases = mutableListOf<Int>()
        private val clears = mutableMapOf<String, Int>()
        private var peak = 0L
        private var distinct = 0L

        override fun begin(main: RenderTarget) {
            check(main.width == W && main.height == H && UiFrame.currentFrameId == first + index)
            check(mc.gameRenderer.gameRenderState().guiRenderState.isHudHidden == step.hidden)
            check((marker.recorded == UiFrame.currentFrameId) == !step.hidden && TerminalHud.isActive == step.open)
            if (round >= CAPTURE_ROUNDS || !step.capture) return
            val encoder = RenderSystem.getDevice().createCommandEncoder()
            val color = checkNotNull(main.colorTexture)
            encoder.clearColorTexture(color, Vector4f(0f, 0f, 0f, 1f))
            for (x in listOf(100, STRIPE)) {
                encoder.clearColorAndDepthTextures(
                    color,
                    Vector4f(1f),
                    checkNotNull(main.depthTexture),
                    0.0,
                    x,
                    0,
                    4,
                    H,
                    0
                )
            }
        }

        override fun mark(layer: String) {
            val name = layer.removePrefix("academy.hud.")
            val now = System.nanoTime()
            layers.lastOrNull()?.let { times[it] = now - start }
            if (name == "terminal") RenderSystem.getDevice().createCommandEncoder().writeTimestamp(queries, 2 * index)
            layers.add(name)
            start = System.nanoTime()
        }

        override fun terminalComplete() {
            times["terminal"] = System.nanoTime() - start
            RenderSystem.getDevice().createCommandEncoder().writeTimestamp(queries, 2 * index + 1)
        }

        override fun acquired(target: RenderTarget, descriptor: RenderTargetDescriptor) {
            check(layers.last() == "terminal" && target.width == W && target.height == H)
            val expectedHeld = when (borrows.size) {
                0 -> 0
                1, 2 -> 1
                3 -> 2
                else -> error("Unexpected target for $step")
            }
            check(held.size == expectedHeld)
            check(target.hasDepth() == (borrows.isEmpty() || borrows.size == 1 && depthForContent))
            check(descriptor.color()?.clearColor() != null && target.colorTexture?.format == GpuFormat.RGBA8_UNORM)
            val views = listOfNotNull(target.colorTextureView, target.depthTextureView)
            check(views.none { it.isClosed || it.texture().isClosed })
            val bytes = views.sumOf { it.texture().format.blockSize().toLong() * W * H }
            if (target.hasDepth()) {
                check(
                    descriptor.depth()
                        ?.clearColor() != null && target.depthTexture?.format == GpuFormat.D32_FLOAT_S8_UINT
                )
                clears.merge("depth", 1, Int::plus)
                clears.merge("stencil", 1, Int::plus)
            }
            clears.merge("color", 1, Int::plus)
            check(held.put(target, bytes) == null)
            peak = maxOf(peak, held.values.sum())
            borrows += ids.getOrPut(target) {
                distinct += bytes
                ids.size + 1
            }
        }

        override fun released(target: RenderTarget) {
            check(held.remove(target) != null)
            releases += ids.getValue(target)
        }

        fun finish(): Sample {
            val frame = first + index
            check(UiFrame.currentFrameId == frame && marker.submitted == frame == !step.hidden)
            val expectedLayers = buildList {
                if (!step.hidden) addAll(listOf("ability", "toggle", "equipment", "music", "addons"))
                add("profiler")
                add("inspector")
                if (step.open) add("terminal")
            }
            check(layers == expectedLayers) { "$step $layers" }
            val accounting = TerminalHud.INSTANCE.accounting()
            check(
                accounting == UiFrameAccounting.Snapshot(
                    activeFrames,
                    activeFrames,
                    0,
                    0,
                    0,
                    0
                )
            ) { "$step $accounting" }
            check(held.isEmpty() && borrows.sorted() == releases.sorted())
            val colorOnly = !depthForContent
            if (!step.open) {
                check(borrows.isEmpty() && draws.isEmpty() && passes.isEmpty() && recorder.nanos.isEmpty() && recorder.counters.isEmpty())
            } else {
                val blur = step.radius > 0f
                check(recorder.counters["uiPasses"] == 1L)
                check(draws.takeLast(2) == List(2) { RenderPipelines.SDF_CIRCLE_GLOW }) { "$step $draws" }
                val expected = buildList {
                    add(RenderPipelines.IMAGE_STENCIL_PREMULTIPLIED_ALPHA)
                    if (blur) {
                        add(RenderPipelines.GAUSSIAN_BLUR)
                        add(RenderPipelines.CUTOUT_GAUSSIAN_BLUR)
                        add(RenderPipelines.BLIT_SCREEN_WITH_BLEND)
                    }
                    add(RenderPipelines.BLIT_SCREEN_PREMULTIPLIED_ALPHA)
                }
                check(passes == expected) { "$step $passes" }
                val targets = if (blur) 4 else 2
                val releaseOrder = if (blur) listOf(1, 3, 2, 0) else listOf(1, 0)
                check(borrows.size == targets && releases == releaseOrder.map(borrows::get)) {
                    "$step borrows=$borrows releases=$releases expected=$targets"
                }
                val depth = if (colorOnly) 1 else 2
                check(clears == mapOf("color" to targets, "depth" to depth, "stencil" to depth))
                check(distinct == W.toLong() * H * (4 * ids.size + 8 * depth))
                val contentBytes = if (colorOnly) 4 else 12
                val blurBytes = if (blur) 8 else 0
                check(peak == W.toLong() * H * (12 + maxOf(contentBytes, blurBytes))) { "$step peak=$peak" }
            }
            return Sample(
                frame, round, step, colorOnly, layers, times, recorder.nanos, recorder.counters,
                passes.map { it.location.path }, borrows, releases, peak, distinct, clears, accounting
            )
        }
    }

    private fun collectTimes(): Boolean {
        val period = RenderSystem.getDevice().deviceInfo.timestampPeriod().toDouble()
        check(period > 0.0)
        for ((index, sample) in samples.withIndex()) {
            if (!sample.step.open || sample.deviceNanos != null) continue
            val (start, end) = queries.getValues(2 * index, 2)
            if (start.isEmpty || end.isEmpty) return false
            val delta = end.asLong - start.asLong
            check(delta >= 0)
            sample.deviceNanos = (delta * period).roundToLong()
        }
        return true
    }

    private fun finish() {
        queries.close()
        marker.close()
        HudLayers.unregister(widget)
        config.blurRadius = originalRadius
        Files.newBufferedWriter(Path.of("hud.json")).use { Gson().toJson(samples, it) }
        val sharp = reference.getValue(Step.SHARP_HIDDEN)
        val blurred = reference.getValue(Step.HIDDEN)
        val filtered = sharp.indices.count { sharp[it] != blurred[it] }
        check(filtered > 0 && sharp[H / 2 * W + STRIPE] != blurred[H / 2 * W + STRIPE])
        for (y in 0 until H) {
            for (x in 80..124) check(sharp[y * W + x] == blurred[y * W + x])
        }
        logger.info(
            "UI_HUD_SMOKE_PASSED frames={} active={} readbacks={} filtered={}",
            samples.size,
            activeFrames,
            readbacks,
            filtered
        )
        NeoForge.EVENT_BUS.unregister(this)
        NeoForge.EVENT_BUS.register(HudInsertionSmoke(snapshot))
    }

    private companion object {
        const val ROUNDS = 4
        const val CAPTURE_ROUNDS = 3
        const val W = 1920
        const val H = 1080
        const val STRIPE = 1706
    }
}

internal class HudInsertionSmoke(private val snapshot: RenderTarget) {
    private enum class Step(val referenced: Boolean = false) {
        VISIBLE(true), CANCEL_LAYER, CANCEL_GUI, HIDDEN, RESTORE(true), RESIZE(true), REBUILT(true),
        REMOUNT(true), REMOUNT_AGAIN(true), CANCEL_HOTBAR(true), UNREGISTER(true), REMOVED, DRAIN
    }

    private class Marker(private val name: String, color: Int, width: Float) : HudLayer {
        private val tree = FrameLayoutWidget().apply {
            fill(color) {
                lp { size(width, 16f) }
            }
        }
        var removals = 0

        override fun id() = name
        override fun root() = tree
        override fun onRemoved() {
            check(!tree.isAttached())
            removals++
        }
    }

    private val mc = Minecraft.getInstance()
    private val first = UiFrame.currentFrameId + 1
    private val lower = Marker("lower", GREEN, 48f)
    private val upper = Marker("upper", BLUE, 16f)
    private val views = IdentityHashMap<GpuTextureView, Int>()
    private val slot = AcademyCraft.academy("after_hotbar")
    private var step = Step.VISIBLE
    private var readbacks = 0
    private var published = 0
    private var drained = 0
    private var sampled: GpuTextureView? = null
    private var layerPosts = 0
    private var guiPosts = 0
    private val differences = mutableListOf<String>()

    init {
        HudLayers.register(lower, HudPlacement.AFTER_HOTBAR)
        HudLayers.register(upper, HudPlacement.AFTER_HOTBAR)
    }

    @SubscribeEvent
    fun beforeGui(event: RenderGuiEvent.Pre) {
        if (step == Step.DRAIN) return
        event.guiGraphics.fill(0, 0, 48, 16, BLACK)
        if (step == Step.CANCEL_GUI) event.isCanceled = true
    }

    @SubscribeEvent
    fun afterGui(@Suppress("unused") event: RenderGuiEvent.Post) {
        if (step == Step.DRAIN) return
        check(step != Step.CANCEL_GUI)
        guiPosts++
    }

    @SubscribeEvent
    fun beforeLayer(event: RenderGuiLayerEvent.Pre) {
        if (step == Step.CANCEL_LAYER && event.name == slot) event.isCanceled = true
        if (step == Step.CANCEL_HOTBAR && event.name == VanillaGuiLayers.HOTBAR) event.isCanceled = true
        if (step != Step.DRAIN && event.name == VanillaGuiLayers.CAMERA_OVERLAYS) event.isCanceled = true
    }

    @SubscribeEvent
    fun afterLayer(event: RenderGuiLayerEvent.Post) {
        if (step == Step.DRAIN) return
        if (event.name == slot) {
            check(step != Step.CANCEL_LAYER)
            layerPosts++
        }
        if (step == Step.HIDDEN) return
        when (event.name) {
            VanillaGuiLayers.HOTBAR -> {
                check(step != Step.CANCEL_HOTBAR)
                event.guiGraphics.fill(0, 0, 48, 16, RED)
            }

            VanillaGuiLayers.CHAT -> event.guiGraphics.fill(32, 0, 48, 16, WHITE)
        }
    }

    @SubscribeEvent
    fun beforeSubmit(@Suppress("unused") event: RenderFrameEvent.Pre) {
        if (step == Step.DRAIN) return
        check(UiFrame.currentFrameId == first + step.ordinal)
        val outputs = mutableListOf<GpuTextureView>()
        val gui = mc.gameRenderer.gameRenderState().guiRenderState
        check(gui.isHudHidden == (step == Step.HIDDEN))
        gui.forEachElement({
            if (it.pipeline() === RenderPipelines.IMAGE_PREMULTIPLIED_ALPHA) outputs += checkNotNull(
                it.textureSetup().texure0()
            )
        }, GuiRenderState.TraverseRange.ALL)
        val count = if (step.referenced) 1 else 0
        check(outputs.size == count) { "$step: $outputs" }
        published += count
        val stats = HudManager.afterHotbarAccounting()
        check(stats.published == published && stats.outstanding == count) { "$step: $stats" }
        sampled = outputs.singleOrNull()?.also { view ->
            check(!view.isClosed && !view.texture().isClosed)
            val id = views.getOrPut(view) { views.size + 1 }
            check(
                id == when (step) {
                    Step.VISIBLE -> 1
                    Step.RESTORE, Step.RESIZE -> 2
                    else -> 3
                }
            ) { "$step view $id" }
        }
        when (step) {
            Step.RESIZE -> mc.resizeGui()
            Step.REMOUNT, Step.REMOUNT_AGAIN -> {
                upper.root().dispatchDetached()
                upper.root().dispatchAttached()
            }

            Step.UNREGISTER -> {
                HudLayers.unregister(lower)
                HudLayers.unregister(upper)
            }

            else -> Unit
        }
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        val captured = step
        val stats = HudManager.afterHotbarAccounting()
        check(stats.outstanding == 0) { "$captured: $stats" }
        if (captured == Step.DRAIN) {
            check(++drained < 300) { "HUD drain timeout, views=${views.size}, readbacks=$readbacks" }
            if (readbacks != Step.DRAIN.ordinal || views.keys.any { !it.isClosed || !it.texture().isClosed }) return
            UiContext.retire(snapshot::destroyBuffers)
            check(differences.isEmpty()) { differences.joinToString() }
            check(stats == UiFrameAccounting.Snapshot(8, 6, 0, 2, 0, 0))
            check(lower.removals == 1 && upper.removals == 1 && guiPosts == 11 && layerPosts == 10)
            AcademyCraft.getLogger()
                .info("UI_HUD_INSERTION_SMOKE_PASSED readbacks={} retired={} {}", readbacks, views.size, stats)
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }
        sampled?.let { check(!it.isClosed && !it.texture().isClosed) }
        val expected = when (captured) {
            Step.VISIBLE, Step.RESTORE, Step.REBUILT, Step.CANCEL_HOTBAR -> listOf(BLUE, GREEN, WHITE)
            Step.REMOUNT, Step.REMOUNT_AGAIN -> listOf(GREEN, GREEN, WHITE)
            Step.HIDDEN, Step.CANCEL_GUI -> listOf(BLACK, BLACK, BLACK)
            else -> listOf(RED, RED, WHITE)
        }
        val scale = mc.window.guiScale
        snapshot.readMainSnapshot(48 * scale, 16 * scale) { image ->
            val actual = listOf(8, 24, 40).map { image.getPixel(it * scale, 8 * scale) }
            if (actual != expected) {
                image.writeToFile(Path.of("insertion-$captured.png"))
                differences += "$captured: $actual, expected $expected"
            }
            readbacks++
        }
        step = Step.entries[step.ordinal + 1]
        if (mc.gui.hud.isHidden != (step == Step.HIDDEN)) mc.gui.hud.toggle()
    }

    private companion object {
        const val BLACK = -0x1000000
        const val WHITE = -1
        const val RED = -0x10000
        const val BLUE = -0xffff01
        const val GREEN = -0xff0100
    }
}
