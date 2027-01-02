package org.academy.api.client.gui.screen

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.FilterMode
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiPipeline
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppedEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.imgui.ImGuiUIDebugger
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UiRecording
import org.academy.api.client.render.post.BackdropBlurEngine
import org.academy.api.client.thread.RenderThread
import org.academy.api.client.vanilla.RenderLoopEvent
import org.academy.api.client.vanilla.ResizeDisplayEvent
import org.academy.api.client.vanilla.WorldCompositeEvent
import java.util.*

class ScreenDispatcher private constructor() {
    private val layers = IdentityHashMap<RenderRoot, LayerState>()
    private val frameLayers = ArrayList<LayerState>()
    private val activeExtractions = ArrayDeque<Extraction>()
    private var nextLayerId = 0
    private val backdropBlur = BackdropBlurEngine()

    private class LayerState(
        val root: RenderRoot,
        val layerId: Int,
        width: Int,
        height: Int
    ) {
        val frames = ScreenFrames()
        val pointer = ScreenPointer(root)
        val context = UiContext().apply { onInvalidated = frames::invalidatePending }
        var rootGeneration = root.rootGeneration
        var target: RenderTarget = createTarget(width, height)
            private set
        var aboveTarget: RenderTarget? = null
            private set
        private var resizePending = false

        private fun createTarget(width: Int, height: Int) =
            TextureTarget("Screen-$layerId", width, height, GpuFormat.RGBA8_UNORM, null)

        fun invalidateTarget() {
            context.invalidateTarget()
            resizePending = true
        }

        fun prepareTarget(width: Int, height: Int) {
            if (!resizePending) return
            val replacement = createTarget(width, height)
            retireTargets()
            target = replacement
            aboveTarget = null
            resizePending = false
        }

        fun retireTargets() {
            UiContext.retire(target::destroyBuffers)
            aboveTarget?.let { UiContext.retire(it::destroyBuffers) }
        }

        fun acquireAbove(): RenderTarget = aboveTarget ?: TextureTarget(
            "Screen-$layerId-above", target.width, target.height, GpuFormat.RGBA8_UNORM, null
        ).also { aboveTarget = it }
    }

    private class Extraction(
        val root: RenderRoot,
        val layer: LayerState?,
        val recording: UiRecording?
    )

    @SubscribeEvent
    fun onResizeDisplay(@Suppress("unused") event: ResizeDisplayEvent) {
        for (layer in layers.values) layer.invalidateTarget()
    }

    @SubscribeEvent(receiveCanceled = true)
    fun onScreenRenderPre(event: ScreenEvent.Render.Pre) {
        val root = event.screen as? RenderRoot ?: return
        val mc = Minecraft.getInstance()
        val w = mc.window
        if (event.isCanceled || !root.readyForExtraction || w.width <= 0 || w.height <= 0) {
            activeExtractions.addLast(Extraction(root, null, null))
            return
        }
        val currentFrameId = UiFrame.currentFrameId
        val layer = layers.getOrPut(root) { LayerState(root, nextLayerId++, w.width, w.height) }
        layer.prepareTarget(w.width, w.height)
        if (layer.rootGeneration != root.rootGeneration) {
            layer.rootGeneration = root.rootGeneration
            layer.context.invalidateRoot()
        }
        val recording = layer.context.record(
            root.root, event.guiGraphics.mouseX().toDouble(), event.guiGraphics.mouseY().toDouble(),
            event.guiGraphics.deltaTracker().getGameTimeDeltaPartialTick(false),
            w.guiScaledWidth.toFloat(), w.guiScaledHeight.toFloat(), w.guiScale.toFloat(),
            w.width, w.height, currentFrameId, "screen", root.javaClass.name, layer.rootGeneration,
            refreshPointer = layer.pointer.update(mc.gui.screen() === root && !ImGuiUtilApi.wantCaptureMouse())
        )
        if (recording != null) layer.frames.publish(recording)
        activeExtractions.addLast(Extraction(root, layer, recording))
    }

    @SubscribeEvent
    fun onScreenRenderPost(event: ScreenEvent.Render.Post) {
        val root = event.screen as? RenderRoot ?: return
        val extraction = activeExtractions
            .lastOrNull { it.root === root }
            ?: return
        activeExtractions.remove(extraction)
        val layer = extraction.layer ?: return
        extraction.recording?.let(layer.frames::discard)
    }

    @SubscribeEvent
    fun onRenderLoop(event: RenderLoopEvent) {
        val failures = UiFailures()
        for (layer in frameLayers) {
            failures.attempt {
                layer.frames.upload { recording ->
                    if (!layer.root.acceptsGeneration(recording.rootGeneration)) layer.context.invalidateRoot()
                    layer.context.submit(layer.target, true, recording, backdropBlur, layer::acquireAbove)
                }
            }
        }
        failures.throwIfAny()
    }

    @SubscribeEvent
    fun onWorldComposite(event: WorldCompositeEvent) {
        val mc = Minecraft.getInstance()
        val mainTarget = mc.gameRenderer.mainRenderTarget()
        (mc.gui.screen() as? RenderRoot)?.let(::renderImGuiInspector)
        ImGuiUtilApi.endFrame(mainTarget)
    }

    private fun finishLayers() {
        val failures = UiFailures()
        layers.entries.removeIf { (root, layer) ->
            layer.frames.finishFrame()
            if (frameLayers.any { it.root === root }) return@removeIf false
            failures.attempt { layer.pointer.update(false) }
            failures.attempt(layer.context::close)
            failures.attempt(layer::retireTargets)
            true
        }
        frameLayers.clear()
        activeExtractions.clear()
        failures.throwIfAny()
    }

    private fun renderImGuiInspector(screen: RenderRoot) {
        if (!ImGuiUIDebugger.enabled) return
        ImGuiUtilApi.ensureFrame()
        ImGuiUtilApi.submit {
            ImGuiUIDebugger.renderContent(
                screen.root,
                Component.translatable(
                    "screen.academy.ui_debug.inspector.live_title",
                    screen.javaClass.simpleName
                ).string
            )
        }
    }

    @SubscribeEvent
    fun onClientStopped(event: ClientStoppedEvent) {
        val failures = UiFailures()
        failures.attempt(backdropBlur::close)
        for (layer in layers.values) {
            layer.frames.finishFrame()
            failures.attempt(layer.context::close)
            failures.attempt(layer.target::destroyBuffers)
            layer.aboveTarget?.let { failures.attempt(it::destroyBuffers) }
        }
        layers.clear()
        frameLayers.clear()
        activeExtractions.clear()
        failures.throwIfAny()
    }

    companion object {
        val logger = AcademyCraft.getLogger()
        private lateinit var INSTANCE: ScreenDispatcher

        @RenderThread
        fun init() {
            INSTANCE = ScreenDispatcher()
            NeoForge.EVENT_BUS.register(INSTANCE)
        }

        @JvmStatic
        @RenderThread
        fun beforeGuiRender() {
            if (!::INSTANCE.isInitialized) return
            val failures = UiFailures()
            for (layer in INSTANCE.frameLayers) {
                failures.attempt {
                    layer.frames.beforeSampling({ layer.root.acceptsGeneration(it.rootGeneration) }) {
                        layer.context.invalidateRoot()
                        layer.context.clearTarget(layer.target)
                    }
                }
            }
            failures.throwIfAny()
        }

        @JvmStatic
        @RenderThread
        fun finishFrame() {
            if (::INSTANCE.isInitialized) INSTANCE.finishLayers()
        }

        internal fun extractLayer(root: RenderRoot, graphics: GuiGraphicsExtractor): Boolean {
            if (!::INSTANCE.isInitialized) return false
            val extraction = INSTANCE.activeExtractions.peekLast() ?: return false
            if (extraction.root !== root) return false
            val layer = extraction.layer ?: return false
            val recording = extraction.recording ?: return false
            if (!root.acceptsGeneration(recording.rootGeneration)) return false
            val registered = layer.frames.reference(recording) {
                layer.target.extractUiOutput(graphics)
            }
            if (registered && layer !in INSTANCE.frameLayers) INSTANCE.frameLayers += layer
            return registered
        }

        internal fun accounting(root: RenderRoot): UiFrameAccounting.Snapshot? =
            INSTANCE.layers[root]?.frames?.snapshot()
    }
}

internal fun RenderTarget.extractUiOutput(graphics: GuiGraphicsExtractor): Boolean {
    val view = colorTextureView ?: return false
    graphics.innerBlit(
        GuiPipeline.TEXTURED_PREMULTIPLIED_ALPHA,
        view,
        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST),
        0, 0, graphics.guiWidth(), graphics.guiHeight(),
        0f, 1f, 1f, 0f, -1
    )
    return true
}
