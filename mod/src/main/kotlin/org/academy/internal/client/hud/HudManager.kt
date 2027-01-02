package org.academy.internal.client.hud

import org.academy.api.common.util.ScopedBinding
import com.mojang.blaze3d.pipeline.RenderTarget
import org.academy.api.client.render.gpu.RenderTargetDescriptor.TextureProperties
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import org.academy.AcademyCraft
import org.academy.AcademyCraftClient
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.imgui.ImGuiUIDebugger
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.GlyphPrewarm
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.hud.terminal.TerminalFrame
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuFormat
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import org.academy.api.client.render.gpu.RenderPipeline
import org.academy.api.client.render.gpu.RenderTargetDescriptor
import org.academy.api.client.render.post.BackdropBlur.applyGaussian
import org.academy.api.common.profiler.AcademyProfiler
import org.academy.internal.client.app.tutorial.TutorialApp
import org.academy.internal.client.hud.ability.AbilityInfoHud
import org.academy.internal.client.hud.ability.ToggleStatusHud
import org.academy.internal.client.misaka.EquipmentLockHud
import org.academy.internal.client.profiler.ProfilerClientHooks
import org.joml.Vector4f
import org.slf4j.Logger

object HudManager {
    internal interface Probe {
        val depthForContent: Boolean
        fun begin(main: RenderTarget)
        fun mark(layer: String)
        fun acquired(target: RenderTarget, descriptor: RenderTargetDescriptor)
        fun released(target: RenderTarget)
    }

    val logger: Logger = AcademyCraft.getLogger()
    internal var terminalRecorder: UiSampleWindow.Recorder? = null
    internal var probe: Probe? = null

    private val addons = HudLayerHost()
    private val afterHotbar = HudGuiOutput()
    private val combat by lazy { UiContext() }
    private val ability by lazy { UiContext() }
    private val toggle by lazy { UiContext() }
    private val equipment by lazy { UiContext() }
    private var recordedFrame = -1L
    private var showAbility = false

    private fun inspectableRoots(): List<Pair<String, WidgetContainer>> = buildList {
        add("ability" to AbilityInfoHud.instance.root)
        add("toggle_status" to ToggleStatusHud.instance.root)
        add("equipment_lock" to EquipmentLockHud.root)
        add("music" to MusicPlaybackHud.root)
        for (overlay in addons.installed) {
            add(overlay.id() to overlay.root())
        }
        add("terminal" to TerminalHud.INSTANCE.root)
    }

    fun initMain() {
        TerminalHud.initMain()
        AbilityInfoHud.initMain()
        ToggleStatusHud.initMain()
        EquipmentLockHud.init()
        MusicPlaybackHud.init()
        addons.sync()
    }

    fun prepareOpening() {
        if (!FontRepository.isFontsReady()) return
        TutorialApp.prepareOpening()
        GlyphPrewarm.onFontsReady(TerminalHud.openingLabels())
    }

    fun close() {
        TutorialApp.discardOpening()
        recordedFrame = -1L
        afterHotbar.close()
        addons.close()
    }

    fun rebuildHudLayouts() {
        afterHotbar.invalidate()
        AbilityInfoHud.instance.rebuildLayout()
        ToggleStatusHud.instance.rebuildLayout()
        addons.rebuildLayouts()
    }

    fun beginFrame() {
        recordedFrame = -1L
        if (AcademyCraftClient.isRenderInitialized()) addons.sync()
    }

    fun extractAfterHotbar(graphics: GuiGraphics) {
        if (!AcademyCraftClient.isRenderInitialized() || !addons.hasAfterHotbar) return
        val mc = Minecraft.getInstance()
        if (mc.level == null || mc.options.hideGui) return
        afterHotbar.reference(graphics, mc.window.width, mc.window.height)
        submitAfterHotbar()
        afterHotbar.draw(graphics)
    }

    fun extract(mc: Minecraft) {
        if (!AcademyCraftClient.isRenderInitialized()) return
        if (mc.level == null) return
        val delta = mc.timer.getGameTimeDeltaPartialTick(false)
        measureTerminal { TerminalHud.INSTANCE.perform(delta) }
        if (mc.options.hideGui) return
        val mouseX = mc.mouseHandler.xpos() * mc.window.guiScaledWidth / mc.window.screenWidth
        val mouseY = mc.mouseHandler.ypos() * mc.window.guiScaledHeight / mc.window.screenHeight
        val info = AbilityInfoHud.instance
        showAbility = info.root.alpha != 0f
        combat.perform(info.combatRoot, mouseX, mouseY, delta)
        if (showAbility) ability.perform(info.root, mouseX, mouseY, delta)
        toggle.perform(ToggleStatusHud.instance.root, mouseX, mouseY, delta)
        equipment.perform(EquipmentLockHud.root, mouseX, mouseY, delta)
        MusicPlaybackHud.perform(mouseX, mouseY, delta)
        addons.record(mouseX, mouseY, delta, addons.hasAfterHotbar)
        recordedFrame = UiFrame.currentFrameId
    }

    fun render() {
        if (!AcademyCraftClient.isRenderInitialized()) return

        ImGuiUtilApi.beginFrame()

        val mc = Minecraft.getInstance()
        val main = mc.mainRenderTarget
        probe?.begin(main)
        if (recordedFrame == UiFrame.currentFrameId) {
            recordedFrame = -1L
            profile("academy.hud.ability") {
                combat.upload(main, false)
                if (showAbility) ability.upload(main, false)
            }
            profile("academy.hud.toggle") { toggle.upload(main, false) }
            profile("academy.hud.equipment") { equipment.upload(main, false) }
            profile("academy.hud.music") { MusicPlaybackHud.render(main) }
            profile("academy.hud.addons") { addons.submit(main) }
        }

        probe?.mark("profiler")
        ProfilerClientHooks.renderOverlay()
        probe?.mark("inspector")
        if (ImGuiUIDebugger.enabled) {
            ImGuiUtilApi.submit {
                for ((name, root) in inspectableRoots()) {
                    ImGuiUIDebugger.renderContent(
                        root,
                        Component.translatable(
                            "screen.academy.ui_debug.inspector.hud_title", name
                        ).string
                    )
                }
            }
        }
    }

    fun renderTerminal() {
        if (!AcademyCraftClient.isRenderInitialized() || !TerminalHud.isActive) return
        profile("academy.hud.terminal") {
            measureTerminal { renderTerminal(Minecraft.getInstance().getMainRenderTarget()) }
        }
    }

    fun submitAfterHotbar() {
        afterHotbar.submit(addons.hasAfterHotbar, addons::submitAfterHotbar)
    }

    fun finishFrame() {
        recordedFrame = -1L
        afterHotbar.finishFrame()
        addons.finishFrame()
    }

    internal fun afterHotbarAccounting() = afterHotbar.snapshot()

    private inline fun profile(name: String, block: () -> Unit) {
        probe?.mark(name)
        AcademyProfiler.push(name)
        try {
            block()
        } finally {
            AcademyProfiler.pop()
        }
    }

    private inline fun measureTerminal(crossinline action: () -> Unit) {
        val recorder = terminalRecorder
        if (recorder == null) action()
        else ScopedBinding.where(UiSampleWindow.active, recorder).run { action() }
    }

    private fun renderTerminal(main: RenderTarget) {
        TerminalHud.INSTANCE.consumeFrame(main.width, main.height) { frame -> compositeTerminal(main, frame) }
    }

    private fun compositeTerminal(main: RenderTarget, frame: TerminalFrame): Boolean {
        val width = frame.width
        val height = frame.height
        val mainColor = Graphics.colorView(main)
        val clear = Vector4f(0f)
        val color = TextureProperties(clear, GpuFormat.RGBA8_UNORM)
        val projected =
            RenderTargetDescriptor(width, height, color, TextureProperties(clear, GpuFormat.D32_FLOAT_S8_UINT))
        val rgba = RenderTargetDescriptor(width, height, color, null)
        withTarget(projected) { ui ->
            val uiColor = Graphics.colorView(ui)
            val uiDepth = Graphics.depthView(ui) ?: return false
            withTarget(if (probe?.depthForContent == true) projected else rgba) { content ->
                if (!TerminalHud.INSTANCE.render(frame, content, uiColor, uiDepth)) return false
            }
            if (frame.blurRadius > 0f) {
                withTarget(rgba) { blur ->
                    val blurColor = Graphics.colorView(blur)
                    withTarget(rgba) { swap ->
                        val swapColor = Graphics.colorView(swap)
                        applyGaussian(mainColor, blurColor, uiDepth, swapColor, width, height, frame.blurRadius)
                    }
                    blit(mainColor, blurColor, Render.RenderPipelines.BLIT_SCREEN_WITH_BLEND)
                }
            }
            blit(mainColor, uiColor, Render.RenderPipelines.BLIT_SCREEN_PREMULTIPLIED_ALPHA)
        }
        return true
    }

    private inline fun withTarget(descriptor: RenderTargetDescriptor, draw: (RenderTarget) -> Unit) {
        val pool = Render.Buffers.getResourcePool()
        val target = pool.acquire(descriptor)
        try {
            probe?.acquired(target, descriptor)
            draw(target)
        } finally {
            pool.release(descriptor, target)
            probe?.released(target)
        }
    }

    private fun blit(output: GpuTextureView, source: GpuTextureView, pipeline: RenderPipeline) {
        val sampler = Graphics.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
        Render.runBlitPass(
            output, pipeline, Render.Buffers.getInstance().fsQuadVBNDC,
            listOf(TextureBinding("Sampler0", source, sampler)), emptyList(), false
        )
    }
}
