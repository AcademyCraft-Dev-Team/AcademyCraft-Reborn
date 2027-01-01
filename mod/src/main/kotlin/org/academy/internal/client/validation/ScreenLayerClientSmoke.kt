package org.academy.internal.client.validation

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Overlay
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.state.gui.GuiRenderState
import net.minecraft.network.chat.Component
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.dsl.empty
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.screen.RenderRoot
import org.academy.api.client.gui.screen.ScreenDispatcher
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.render.Render
import org.academy.api.client.vanilla.WorldCompositeEvent
import org.joml.Vector4f
import org.lwjgl.sdl.SDLMouse
import java.nio.file.Path
import java.util.*

class ScreenLayerClientSmoke {
    private enum class Step(val layers: Int) {
        START(0), BASE(1), STACK(2), CANCEL(1), EARLY(1), VANILLA(1), OVERLAY(0), RESTORE(1), POP(1), RESIZE(1), DRAIN(0)
    }

    private class Layer : UiScreen(Component.empty()) {
        lateinit var hit: Widget

        override fun onInit() {
            root.apply {
                fill(0xffff0000.toInt()) {
                    lp {
                        size(32f, 32f)
                    }
                }

                hit = empty {
                    lp { matchParent() }

                    isClickable = true
                }
            }
        }

        override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) = Unit
    }

    private class CustomScreen : Screen(Component.empty()), RenderRoot {
        override val root = FrameLayoutWidget().apply {
            fill(0xff00ff00.toInt()) {
                lp {
                    size(32f, 32f)
                    marginLeft(32f)
                }
            }
        }

        override fun init() = root.dispatchAttached()

        override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
            check(extractUiLayer(graphics))
        }

        override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) = Unit

        override fun removed() {
            super.removed()
            root.dispatchDetached()
        }
    }

    private class Plain : Screen(Component.empty()) {
        override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) = Unit
    }

    private val logger = AcademyCraft.getLogger()
    private val mc = Minecraft.getInstance()
    private val views = IdentityHashMap<GpuTextureView, Int>()
    private val failures = mutableListOf<String>()
    private lateinit var a: Layer
    private lateinit var b: CustomScreen
    private var step = Step.START
    private var round = 1
    private var frame = 0L
    private var pending = 0
    private var drainedFrames = 0
    private var cancellations = 0
    private var submitted = 0
    private lateinit var beforeResize: GpuTextureView

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun cancelBeforeRecording(event: ScreenEvent.Render.Pre) {
        if (step == Step.EARLY && event.screen === b) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun cancel(event: ScreenEvent.Render.Pre) {
        if (step == Step.CANCEL && event.screen === b) {
            check(ScreenDispatcher.accounting(b)?.outstanding == 1)
            event.isCanceled = true
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun afterExtraction(event: ScreenEvent.Render.Post) {
        if (step == Step.EARLY && event.screen === b) {
            check(ScreenDispatcher.accounting(b) == null)
            cancellations++
        }
        if (step == Step.CANCEL && event.screen === b) {
            val stats = checkNotNull(ScreenDispatcher.accounting(b))
            check(stats.published == 2 && stats.consumed == 1 && stats.discarded == 1)
            cancellations++
        }
    }

    @SubscribeEvent
    fun beforeRender(@Suppress("unused") event: RenderFrameEvent.Pre) {
        if (step == Step.START || step == Step.DRAIN) return
        frame++
        check(UiFrame.currentFrameId == frame)
        val outputs = mutableListOf<GpuTextureView>()
        mc.gameRenderer.gameRenderState().guiRenderState.forEachElement({
            if (it.pipeline() === Render.RenderPipelines.IMAGE_PREMULTIPLIED_ALPHA) {
                outputs += checkNotNull(it.textureSetup().texure0())
            }
        }, GuiRenderState.TraverseRange.ALL)
        check(outputs.size == step.layers && outputs.none { it.isClosed }) { "$step: $outputs" }
        if (step == Step.STACK) check(outputs.first().texture() !== outputs.last().texture())
        if (step in Step.STACK..Step.RESTORE) {
            check(!a.hit.isHovered && !a.hit.isPressed) { "$step: A still active in background" }
        }
        if (step == Step.POP) {
            val x = mc.mouseHandler.getScaledXPos(mc.window)
            val y = mc.mouseHandler.getScaledYPos(mc.window)
            check(a.hit.isMouseOver(x, y)) { "Pointer outside test area: ($x, $y)" }
            check(a.hit.isHovered && !a.hit.isPressed) { "A not restored after pop at ($x, $y)" }
            beforeResize = outputs.single()
        }
        if (step == Step.RESIZE) check(outputs.single() !== beforeResize)
        val ids = outputs.map { views.getOrPut(it) { views.size + 1 } }
        val outstanding = listOf<RenderRoot>(a, b).sumOf { ScreenDispatcher.accounting(it)?.outstanding ?: 0 }
        check(outstanding == step.layers) { "$step: $outstanding outstanding" }
        logger.info("UI_SMOKE frame={} round={} step={} views={} pending={}", frame, round, step, ids, outstanding)
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun beforeSampling(@Suppress("unused") event: WorldCompositeEvent) {
        if (step == Step.START || step == Step.DRAIN) return
        val pending = listOf<RenderRoot>(a, b).sumOf { ScreenDispatcher.accounting(it)?.outstanding ?: 0 }
        check(pending == step.layers) { "$step: $pending waiting for sampling" }
        val color = checkNotNull(mc.gameRenderer.mainRenderTarget().colorTexture)
        RenderSystem.getDevice().createCommandEncoder().clearColorTexture(color, Vector4f(0f))
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        val gui = mc.gui
        if (step == Step.START) {
            if (!mc.isGameLoadFinished || gui.overlay() != null) return
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/screen"))
            frame = UiFrame.currentFrameId
            logger.info("UI_SMOKE {}x{} scale={}", mc.window.width, mc.window.height, mc.window.guiScale)
        } else if (step == Step.DRAIN) {
            check(++drainedFrames <= 300) { "Readbacks pending: $pending, live outputs: ${views.keys.count { !it.isClosed }}" }
            if (pending != 0 || views.keys.any { !it.isClosed || !it.texture().isClosed }) return
            check(cancellations == 2 * round) { "Missing Post: $cancellations cancellations" }
            check(failures.isEmpty()) { failures.first() }
            logger.info("UI_SCREEN_SMOKE_PASSED rounds={} readbacks={} retired={}", round, submitted, views.size)
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        } else {
            for (layer in listOf<RenderRoot>(a, b)) {
                val stats = ScreenDispatcher.accounting(layer) ?: continue
                check(stats.outstanding == 0 && stats.consumed + stats.discarded == stats.published) { "$step: $stats" }
            }
            readback(step, round)
        }
        step = when (step) {
            Step.START -> {
                a = Layer()
                b = CustomScreen()
                gui.setScreen(a)
                SDLMouse.SDL_WarpMouseInWindow(mc.window.handle(), 32f, 32f)
                mc.mouseHandler.resyncMousePosition()
                Step.BASE
            }

            Step.BASE -> {
                a.mouseMoved(16.0, 16.0)
                a.root.dispatchEvent(MouseEvent.createPressEvent(16.0, 16.0, 0))
                check(a.hit.isHovered && a.hit.isPressed)
                gui.pushScreenLayer(b)
                Step.STACK
            }

            Step.STACK -> Step.CANCEL
            Step.CANCEL -> Step.EARLY
            Step.EARLY -> {
                gui.popScreenLayer()
                gui.pushScreenLayer(Plain())
                Step.VANILLA
            }

            Step.VANILLA -> {
                gui.setOverlay(object : Overlay() {
                    override fun extractRenderState(
                        graphics: GuiGraphicsExtractor,
                        mouseX: Int,
                        mouseY: Int,
                        a: Float
                    ) = Unit
                })
                Step.OVERLAY
            }

            Step.OVERLAY -> {
                gui.setOverlay(null)
                Step.RESTORE
            }

            Step.RESTORE -> {
                gui.popScreenLayer()
                Step.POP
            }

            Step.POP -> {
                mc.resizeGui()
                check(!beforeResize.isClosed && !beforeResize.texture().isClosed) { "Inline destruction on resize" }
                Step.RESIZE
            }

            Step.RESIZE -> if (round < 20) {
                round++
                b = CustomScreen()
                Step.BASE
            } else {
                gui.setScreen(Plain())
                Step.DRAIN
            }

            Step.DRAIN -> error("Already drained")
        }
    }

    private fun readback(step: Step, round: Int) {
        val scale = mc.window.guiScale
        val width = 64 * scale
        val height = 32 * scale
        pending++
        submitted++
        readUiPixels(width, height) { image ->
            var differences = 0
            for (y in 0 until height) for (x in 0 until width) {
                val expected = when {
                    step.layers >= 1 && x < width / 2 -> 0xffff0000.toInt()
                    step.layers == 2 && x >= width / 2 -> 0xff00ff00.toInt()
                    else -> 0
                }
                if (image.getPixel(x, y) != expected) differences++
            }
            if (round == 1 || differences > 0 && failures.isEmpty()) image.writeToFile(Path.of("$round-$step.png"))
            if (differences > 0) failures += "$round-$step: $differences differing pixels"
            pending--
        }
    }
}
