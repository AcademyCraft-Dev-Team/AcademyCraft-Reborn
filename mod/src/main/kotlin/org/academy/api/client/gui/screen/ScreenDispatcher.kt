package org.academy.api.client.gui.screen

import org.academy.api.client.gui.GuiRenderTarget
import org.academy.api.client.render.gpu.Graphics
import com.mojang.blaze3d.pipeline.RenderTarget
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.event.GameShuttingDownEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.imgui.ImGuiUIDebugger
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.render.post.BackdropBlurEngine
import org.academy.api.client.thread.RenderThread
import org.academy.api.client.vanilla.ResizeDisplayEvent
import org.academy.api.client.vanilla.WorldCompositeEvent

class ScreenDispatcher private constructor() {
    private val renderTarget: RenderTarget
    private val aboveTarget: RenderTarget
    private val backdropBlur = BackdropBlurEngine()
    private val uiContext: UiContext

    init {
        val window = Minecraft.getInstance().window
        renderTarget = Graphics.target("Screen", window.width, window.height, true)
        aboveTarget =
            Graphics.target("Screen-above", window.width, window.height, true)
        uiContext = UiContext()
    }

    @SubscribeEvent
    fun onResizeDisplay(event: ResizeDisplayEvent) {
        renderTarget.resize(event.width, event.height, Minecraft.ON_OSX)
        aboveTarget.resize(event.width, event.height, Minecraft.ON_OSX)
    }

    @SubscribeEvent
    fun onScreenRenderPre(event: ScreenEvent.Render.Pre) {
        val mc = Minecraft.getInstance()
        val screen = mc.screen
        if (screen == null || screen !== event.screen || screen !is RenderRoot) return
        val w = mc.window
        uiContext.perform(
            screen.root,
            mc.mouseHandler.xpos() * w.guiScaledWidth / w.screenWidth, mc.mouseHandler.ypos() * w.guiScaledHeight / w.screenHeight,
            mc.timer.gameTimeDeltaTicks
        )
        val env = UiEnvironment.get()
        uiContext.uploadSplit(
            renderTarget, true,
            env.physicalWidth / env.guiScale, env.physicalHeight / env.guiScale,
            aboveTarget, uiContext.blurRegions(), backdropBlur
        )
    }

    @SubscribeEvent
    fun onWorldComposite(@Suppress("unused") event: WorldCompositeEvent) {
        val mc = Minecraft.getInstance()
        val mainTarget = mc.mainRenderTarget
        val screen = mc.screen as? RenderRoot
        if (screen != null) renderImGuiInspector(screen)
        ImGuiUtilApi.endFrame(mainTarget)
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
    fun onClientStopped(@Suppress("unused") event: GameShuttingDownEvent) {
        uiContext.close()
        backdropBlur.close()
        renderTarget.destroyBuffers()
        aboveTarget.destroyBuffers()
    }

    companion object {
        val logger = AcademyCraft.getLogger()
        private lateinit var INSTANCE: ScreenDispatcher

        @RenderThread
        fun init() {
            INSTANCE = ScreenDispatcher()
            NeoForge.EVENT_BUS.register(INSTANCE)
        }

        internal fun draw(graphics: GuiGraphics) {
            GuiRenderTarget.blit(graphics, getRenderTarget(), 0, 0, graphics.guiWidth(), graphics.guiHeight())
        }

        fun getRenderTarget(): RenderTarget {
            return INSTANCE.renderTarget
        }
    }
}
