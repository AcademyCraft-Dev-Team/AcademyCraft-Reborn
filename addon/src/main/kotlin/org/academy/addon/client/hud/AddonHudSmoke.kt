package org.academy.addon.client.hud

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.buffers.GpuBuffer
import net.minecraft.client.Minecraft
import net.minecraft.server.MinecraftServer
import net.minecraft.util.ARGB
import net.minecraft.world.level.levelgen.WorldOptions
import net.minecraft.world.level.levelgen.presets.WorldPresets
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.RenderHudLayerEvent
import net.neoforged.neoforge.client.gui.VanillaHudLayers
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.hud.HudLayer
import org.academy.api.client.hud.HudLayers
import org.academy.api.client.hud.HudPlacement
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.Consumer

internal class AddonHudSmoke {
    private enum class Step { LOAD, DEFAULT, INSERTED, REBUILD, REBUILT, UNREGISTER, REMOVED, DRAIN }

    private class Marker(private val name: String, private val color: Int) : HudLayer {
        private val tree = FrameLayoutWidget()
        var removals = 0
        var rebuilds = 0

        override fun id() = name
        override fun root() = tree
        override fun initMain() = build(color)

        override fun rebuildLayout() {
            rebuilds++
            build(YELLOW)
        }

        private fun build(tint: Int) {
            tree.apply {
                clearChildren()

                fill(tint) {
                    lp { size(64f, 16f) }
                }

                if (tint == GREEN) {
                    fill(0x8000ff00.toInt()) {
                        lp {
                            size(16f, 16f)
                            marginLeft(64f)
                        }
                    }
                }
            }
        }

        override fun onRemoved() {
            check(!tree.isAttached())
            removals++
        }
    }

    private val front = Marker("addon.front", GREEN)
    private val back = Marker("addon.back", WHITE)
    private val pixels = mutableMapOf<Step, List<Int>>()
    private var step = Step.LOAD
    private var frames = 0

    private val frameStart = Consumer<RenderFrameEvent.Pre> { beforeRender() }
    private val frameEnd = Consumer<RenderFrameEvent.Post> { afterRender() }

    fun start(mc: Minecraft) {
        check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/screen"))
        mc.options.pauseOnLostFocus = false
        mc.options.renderDistance().set(2)
        mc.options.simulationDistance().set(5)
        val world = Files.createTempDirectory(Files.createDirectories(Path.of("saves")), "hud-").fileName.toString()
        NeoForge.EVENT_BUS.register(this)
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre::class.java, frameStart)
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post::class.java, frameEnd)
        mc.createWorldOpenFlows().createFreshLevel(
            world, MinecraftServer.DEMO_SETTINGS, WorldOptions.DEMO_OPTIONS, WorldPresets::createTestWorldDimensions,
            checkNotNull(mc.gui.screen())
        )
    }

    @SubscribeEvent
    fun cancelVignette(event: RenderHudLayerEvent.Pre) {
        if (step in Step.DEFAULT..Step.REMOVED && event.name == VanillaHudLayers.CAMERA_OVERLAYS) event.isCanceled =
            true
    }

    @SubscribeEvent
    fun onLayer(event: RenderHudLayerEvent.Post) {
        if (step !in Step.DEFAULT..Step.REMOVED) return
        when (event.name) {
            VanillaHudLayers.HOTBAR -> event.guiGraphics.fill(if (step == Step.REBUILD) 0 else 16, 0, 80, 16, RED)
            VanillaHudLayers.CHAT -> event.guiGraphics.fill(48, 0, 64, 16, BLUE)
        }
    }

    private fun beforeRender() {
        when (step) {
            Step.REBUILD -> {
                Minecraft.getInstance().resizeGui()
                check(front.rebuilds == 1)
            }

            Step.UNREGISTER -> HudLayers.unregister(front)
            else -> Unit
        }
    }

    private fun afterRender() {
        val mc = Minecraft.getInstance()
        check(++frames < 6000) { "Addon HUD timeout at $step, pixels=$pixels" }
        if (step == Step.LOAD) {
            if (mc.level == null || mc.player == null || mc.gui.screen() != null || mc.gui.overlay() != null) return
            HudLayers.register(front)
            HudLayers.register(back)
        } else if (step == Step.DRAIN) {
            if (pixels.size != 6) return
            val base = listOf(WHITE, RED, BLUE, RED)
            val rebuilt = listOf(YELLOW, RED, BLUE, RED)
            val expected = mapOf(
                Step.DEFAULT to base,
                Step.INSERTED to listOf(GREEN, GREEN, BLUE, 0xff7f8000.toInt()),
                Step.REBUILD to listOf(RED, RED, BLUE, RED),
                Step.REBUILT to listOf(YELLOW, YELLOW, BLUE, RED),
                Step.UNREGISTER to rebuilt,
                Step.REMOVED to rebuilt
            )
            check(pixels == expected) { "Addon HUD pixels: $pixels, expected $expected" }
            check(front.removals == 2 && back.removals == 2)
            AcademyCraft.getLogger()
                .info("ADDON_HUD_SMOKE_PASSED pixels={} removed={}", pixels, front.removals + back.removals)
            NeoForge.EVENT_BUS.unregister(this)
            NeoForge.EVENT_BUS.unregister(frameStart)
            NeoForge.EVENT_BUS.unregister(frameEnd)
            mc.stop()
            return
        } else {
            readMarkers(mc, step)
            if (step == Step.DEFAULT) {
                HudLayers.unregister(front)
                HudLayers.unregister(back)
                HudLayers.register(front, HudPlacement.AFTER_HOTBAR)
                HudLayers.register(back)
            }
            if (step == Step.REMOVED) HudLayers.unregister(back)
        }
        step = Step.entries[step.ordinal + 1]
    }

    private fun readMarkers(mc: Minecraft, captured: Step) {
        val target = mc.gameRenderer.mainRenderTarget()
        val device = RenderSystem.getDevice()
        val scale = mc.window.guiScale
        val width = 80 * scale
        val buffer =
            device.createBuffer({ "Addon HUD row" }, GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_MAP_READ, 4L * width)
        device.createCommandEncoder().copyTextureToBuffer(checkNotNull(target.colorTexture), buffer, 0, 0, 0, target.height - 8 * scale - 1, width, 1)
        RenderSystem.queueFencedTask {
            buffer.use {
                it.map(true, false).use { mapped ->
                    pixels[captured] =
                        listOf(8, 24, 56, 72).map { x -> ARGB.fromABGR(mapped.data().getInt(4 * x * scale)) }
                }
            }
        }
    }

    private companion object {
        const val WHITE = -1
        const val GREEN = -0xff0100
        const val YELLOW = -0x100
        const val RED = -0x10000
        const val BLUE = -0xffff01
    }
}
