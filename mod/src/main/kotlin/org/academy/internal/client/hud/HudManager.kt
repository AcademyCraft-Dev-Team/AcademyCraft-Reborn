package org.academy.internal.client.hud

import com.mojang.blaze3d.resource.RenderTargetDescriptor
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.FilterMode
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import org.academy.AcademyCraft
import org.academy.AcademyCraftClient
import org.academy.api.client.ability.ClientAddonHooks
import org.academy.api.client.gui.imgui.ImGuiUIDebugger
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.render.post.BackdropBlur.applyGaussian
import org.academy.api.client.thread.RenderThread
import org.academy.api.client.vanilla.MainLoopEvent
import org.academy.api.common.profiler.AcademyProfiler
import org.academy.internal.client.hud.ability.AbilityInfoHud
import org.academy.internal.client.hud.ability.ToggleStatusHud
import org.academy.internal.client.misaka.EquipmentLockHud
import org.academy.internal.client.profiler.ProfilerClientHooks
import org.joml.Vector4f
import org.slf4j.Logger
import java.util.concurrent.atomic.AtomicBoolean

@EventBusSubscriber(Dist.CLIENT)
object HudManager {
    val logger: Logger = AcademyCraft.getLogger()

    fun initRender() {
    }

    private fun inspectableRoots(): List<Pair<String, WidgetContainer>> = buildList {
        add("ability" to AbilityInfoHud.instance.root)
        add("toggle_status" to ToggleStatusHud.instance.root)
        add("equipment_lock" to EquipmentLockHud.root)
        add("music" to MusicPlaybackHud.root)
        for (overlay in ClientAddonHooks.hudOverlays()) {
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
        for (overlay in ClientAddonHooks.hudOverlays()) {
            overlay.initMain()
        }
    }

    fun rebuildHudLayouts() {
        AbilityInfoHud.instance.rebuildLayout()
        ToggleStatusHud.instance.rebuildLayout()
        for (overlay in ClientAddonHooks.hudOverlays()) {
            overlay.rebuildLayout()
        }
    }

    @RenderThread
    fun resize(width: Int, height: Int) {
        rebuildHudLayouts()
    }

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
        EquipmentLockHud.perform(mouseX, mouseY, deltaPartialTick)
        MusicPlaybackHud.perform(mouseX, mouseY, deltaPartialTick)
        for (overlay in ClientAddonHooks.hudOverlays()) {
            overlay.perform(mouseX, mouseY, deltaPartialTick)
        }
    }

    fun render() {
        if (!AcademyCraftClient.isRenderInitialized()) return

        ImGuiUtilApi.beginFrame()

        val mc = Minecraft.getInstance()
        val main = mc.gameRenderer.mainRenderTarget()
        val width = main.width
        val height = main.height

        val pool = Render.Buffers.getResourcePool()

        val vec4Zero = Vector4f(0f)
        val descTemp = RenderTargetDescriptor(
            width, height,
            RenderTargetDescriptor.TextureProperties(vec4Zero, GpuFormat.RGBA8_UNORM),
            RenderTargetDescriptor.TextureProperties(vec4Zero, GpuFormat.D32_FLOAT_S8_UINT)
        )
        val descBlur = RenderTargetDescriptor(
            width, height,
            RenderTargetDescriptor.TextureProperties(vec4Zero, GpuFormat.RGBA8_UNORM),
            null
        )

        val ui = pool.acquire(descTemp)
        val blur = pool.acquire(descBlur)

        try {
            val mainColor = main.colorTextureView
            val uiColor = ui.colorTextureView
            val uiDepth = ui.depthTextureView
            val blurColor = blur.colorTextureView
            if (mainColor == null || uiColor == null || uiDepth == null || blurColor == null) return

            val drewStencil = AtomicBoolean()

            AcademyProfiler.push("academy.hud.terminal")
            if (!mc.gameRenderer.gameRenderState().guiRenderState.isHudHidden) {
                AcademyProfiler.popPush("academy.hud.ability")
                AbilityInfoHud.instance.render(main)
                AcademyProfiler.popPush("academy.hud.toggle")
                ToggleStatusHud.instance.render(main)
                EquipmentLockHud.render(main)
                MusicPlaybackHud.render(main)
                for (overlay in ClientAddonHooks.hudOverlays()) {
                    overlay.render(main)
                }
            }
            TerminalHud.INSTANCE.render(width, height, uiColor, uiDepth, drewStencil)
            AcademyProfiler.pop()

            if (drewStencil.get()) {
                applyGaussian(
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
        } finally {
            pool.release(descTemp, ui)
            pool.release(descBlur, blur)
        }
    }
}
