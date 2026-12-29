package org.academy.api.client.hud

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.resource.RenderTargetDescriptor
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.FilterMode
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import org.academy.AcademyCraft
import org.academy.AcademyCraftClient
import org.academy.api.client.hud.ability.AbilityInfoHud
import org.academy.api.client.hud.ability.ControlledTargetsHud
import org.academy.api.client.hud.ability.ToggleStatusHud
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.gui.imgui.ImGuiUIDebugger
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.render.post.BackdropBlur
import org.academy.api.client.thread.RenderThread
import org.academy.api.client.vanilla.MainLoopEvent
import org.academy.api.common.profiler.AcademyProfiler
import org.academy.internal.client.profiler.ProfilerClientHooks
import org.academy.internal.client.hud.MusicPlaybackHud
import org.academy.internal.client.misaka.EquipmentLockHud
import org.joml.Vector4f
import org.slf4j.Logger
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 负责管理本模组内置的 UI 帧缓冲区与 HUD 喵
 */
@EventBusSubscriber(Dist.CLIENT)
object HudManager {
    val logger: Logger = AcademyCraft.getLogger()

    fun initRender() {
    }

    private fun inspectableRoots(): List<Pair<String, WidgetContainer>> = listOf(
        "ability" to AbilityInfoHud.instance.root,
        "toggle_status" to ToggleStatusHud.instance.root,
        "mental_control" to ControlledTargetsHud.instance.root,
        "equipment_lock" to EquipmentLockHud.root,
        "music" to MusicPlaybackHud.root,
        "terminal" to TerminalHud.INSTANCE.root,
    )

    fun initMain() {
        TerminalHud.initMain()
        AbilityInfoHud.initMain()
        ToggleStatusHud.initMain()
        ControlledTargetsHud.initMain()
        EquipmentLockHud.init()
        MusicPlaybackHud.init()
    }

    fun rebuildHudLayouts() {
        AbilityInfoHud.instance.rebuildLayout()
        ToggleStatusHud.instance.rebuildLayout()
        ControlledTargetsHud.instance.rebuildLayout()
    }

    @RenderThread
    fun resize(width: Int, height: Int) {
    }

    /**
     * 由 Main 线程调用喵, 生成 SubmittedCommand 列表喵
     */
    @SubscribeEvent
    fun onMainLoop(event: MainLoopEvent?) {
        if (!AcademyCraftClient.isRenderInitialized()) return

        val mc = Minecraft.getInstance()
        val w = mc.window
        val m = mc.mouseHandler
        val mouseX = m.getScaledXPos(w)
        val mouseY = m.getScaledYPos(w)
        val deltaPartialTick = mc.deltaTracker.getGameTimeDeltaPartialTick(false)
        TerminalHud.INSTANCE.perform(mouseX, mouseY, deltaPartialTick)
        AbilityInfoHud.instance.perform(mouseX, mouseY, deltaPartialTick)
        ToggleStatusHud.instance.perform(mouseX, mouseY, deltaPartialTick)
        ControlledTargetsHud.instance.perform(mouseX, mouseY, deltaPartialTick)
        EquipmentLockHud.perform(mouseX, mouseY, deltaPartialTick)
        MusicPlaybackHud.perform(mouseX, mouseY, deltaPartialTick)
    }

    fun render() {
        if (!AcademyCraftClient.isRenderInitialized()) return

        val mc = Minecraft.getInstance()
        val main = mc.gameRenderer.mainRenderTarget()
        val width = main.width
        val height = main.height

        val pool = Render.Buffers.getResourcePool()
        val descTemp = RenderTargetDescriptor(width, height, true, true, Vector4f(0f), GpuFormat.RGBA8_UNORM)
        val descBlur = RenderTargetDescriptor(width, height, false, false, Vector4f(0f), GpuFormat.RGBA8_UNORM)

        val ui = pool.acquire(descTemp)
        val blur = pool.acquire(descBlur)

        try {
            val mainColor = main.getColorTextureView()
            val uiColor = ui.getColorTextureView()
            val uiDepth = ui.getDepthTextureView()
            val blurColor = blur.getColorTextureView()
            if (mainColor == null || uiColor == null || uiDepth == null || blurColor == null) return

            val drewStencil = AtomicBoolean()

            AcademyProfiler.push("academy.hud.terminal")
            AcademyProfiler.popPush("academy.hud.ability")
            AbilityInfoHud.instance.render(main)
            AcademyProfiler.popPush("academy.hud.toggle")
            ToggleStatusHud.instance.render(main)
            ControlledTargetsHud.instance.render(main)
            EquipmentLockHud.render(main)
            MusicPlaybackHud.render(main)
            TerminalHud.INSTANCE.render(width, height, uiColor, uiDepth, drewStencil)
            AcademyProfiler.pop()

            if (drewStencil.get()) {
                BackdropBlur.applyGaussian(
                    mainColor,
                    blurColor,
                    uiDepth,
                    width, height,
                    TerminalHud.getBlurRadius()
                )
                Render.runBlitPass(
                    mainColor, Render.RenderPipelines.BLIT_SCREEN_WITH_BLEND,
                    Render.Buffers.getInstance().fsQuadVBNDC,
                    listOf(
                        TextureBinding(
                            "Sampler0", blurColor,
                            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
                        )
                    ), mutableListOf(),
                    false
                )
            }

            Render.runBlitPass(
                mainColor, Render.RenderPipelines.BLIT_SCREEN_PREMULTIPLIED_ALPHA,
                Render.Buffers.getInstance().fsQuadVBNDC,
                listOf(
                    TextureBinding(
                        "Sampler0", uiColor,
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
                    )
                ), mutableListOf(),
                false
            )

            ProfilerClientHooks.renderOverlay()
            if (ImGuiUIDebugger.enabled) {
                ImGuiUIDebugger.renderHud(main, inspectableRoots())
            }
        } finally {
            pool.release(descTemp, ui)
            pool.release(descBlur, blur)
        }
    }
}
