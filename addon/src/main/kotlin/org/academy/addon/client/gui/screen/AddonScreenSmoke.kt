package org.academy.addon.client.gui.screen

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.buffers.GpuBuffer
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.MouseButtonInfo
import net.minecraft.network.chat.Component
import net.neoforged.bus.api.EventPriority
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.addon.client.hud.AddonHudSmoke
import org.academy.addon.common.darkmatter.DarkmatterBlockBehavior
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.screen.ScreenUi
import org.academy.api.client.gui.screen.ScreenUiHost
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.widget.*
import org.academy.api.client.vanilla.RenderLoopEvent
import java.nio.file.Path
import java.util.function.Consumer

class AddonScreenSmoke {
    private class Page : Screen(Component.empty()), ScreenUiHost {
        override val screenUi = ScreenUi()
        lateinit var marker: Widget
        var detached = 0

        override fun init() = screenUi.rebuild {
            marker = fill(if (rootGeneration % 2 == 1L) GREEN else WHITE) {
                lp { size(32f, 32f) }

                isClickable = true

                addOnDetach { detached++ }
            }
        }

        override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean) =
            screenUi.mouseClicked(e) || super.mouseClicked(e, isDoubleClick)

        override fun mouseReleased(e: MouseButtonEvent) = screenUi.mouseReleased(e) || super.mouseReleased(e)

        override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
            graphics.fill(0, 0, 32, 32, BLACK)
        }

        override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
            check(extractUiLayer(graphics))
        }

        override fun removed() {
            screenUi.detach()
            super.removed()
        }
    }

    private lateinit var page: Page
    private val press = MouseButtonEvent(8.0, 8.0, MouseButtonInfo(0, 0))
    private val pixels = mutableListOf<Int>()
    private var step = 0

    private val frameStart = Consumer<RenderFrameEvent.Pre> { beforeSubmit() }
    private val renderLoop = Consumer<RenderLoopEvent> { afterSubmit() }
    private val frameEnd = Consumer<RenderFrameEvent.Post> { afterRender() }

    fun start() {
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre::class.java, frameStart)
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, RenderLoopEvent::class.java, renderLoop)
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post::class.java, frameEnd)
    }

    private fun beforeSubmit() {
        if (step != 2) return
        val old = page.marker
        check(old.isPressed)
        page.resize(page.width, page.height)
        check(!old.isAttached() && !old.isPressed && page.rootGeneration == 2L)
    }

    private fun afterSubmit() {
        when (step) {
            5 -> {
                page.resize(page.width, page.height)
                check(page.rootGeneration == 4L)
            }

            7 -> page.screenUi.detach()
        }
    }

    private fun afterRender() {
        val mc = Minecraft.getInstance()
        when (step) {
            0 -> {
                if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
                check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/screen"))
                checkDarkmatterScreens()
                page = Page()
                mc.gui.pushScreenLayer(page)
            }

            1 -> {
                readMarker(mc)
                check(page.mouseClicked(press, false) && page.marker.isPressed)
            }

            2 -> {
                readMarker(mc)
                check(page.mouseReleased(press) && !page.marker.isPressed)
            }

            3 -> {
                readMarker(mc)
                mc.gui.popScreenLayer()
                check(!page.root.isAttached() && page.detached == 2)
                mc.gui.pushScreenLayer(page)
                check(page.rootGeneration == 3L)
            }

            4, 5, 6, 7 -> {
                readMarker(mc)
                if (step == 7) {
                    mc.gui.popScreenLayer()
                    check(!page.root.isAttached() && page.detached == 4)
                }
            }

            else -> {
                check(step < 300) { "Pending readbacks: $pixels" }
                if (pixels.size == 7) {
                    check(
                        pixels == listOf(
                            GREEN,
                            BLACK,
                            WHITE,
                            GREEN,
                            BLACK,
                            WHITE,
                            BLACK
                        )
                    ) { "Screen pixels: $pixels" }
                    AcademyCraft.getLogger()
                        .info("ADDON_SCREEN_SMOKE_PASSED pixels={} detached={}", pixels, page.detached)
                    NeoForge.EVENT_BUS.unregister(frameStart)
                    NeoForge.EVENT_BUS.unregister(renderLoop)
                    NeoForge.EVENT_BUS.unregister(frameEnd)
                    AddonHudSmoke().start(mc)
                }
            }
        }
        step++
    }

    private fun checkDarkmatterScreens() {
        for ((width, height) in listOf(640 to 360, 248 to 180)) {
            val shaping = DarkmatterShapingScreen()
            shaping.checkPanel(width, height, "darkmatter_shaping") {
                val layout = DarkmatterShapingScreen.computeLayout(width, height)
                val batches = children.getValue("batches") as WidgetContainer
                val count = batches.children.getValue("count") as TextInputWidget
                val plus = batches.children.getValue("plus") as ButtonWidget
                val minus = batches.children.getValue("minus") as ButtonWidget
                check(batches.x == layout.batchX().toFloat() && count.width == 26f)
                check(count.text == "1" && !minus.isEnabled && plus.isEnabled)
                checkNotNull(plus.onClickListener).onClick(plus)
                check(count.text == "2" && minus.isEnabled)
                count.text = "99"
                check(!plus.isEnabled && !children.getValue("create").isEnabled)
                check(children.getValue("shape_scroll").width == layout.shapeBtnW + 1f)
            }

            val behavior = DarkmatterBlockBehaviorScreen(shaping, DarkmatterBlockBehavior.NONE, false) { _, _ ->
                error("Opening the behavior panel must not save changes")
            }
            behavior.checkPanel(width, height, "behavior") {
                val scroll = children.getValue("scroll") as ScrollPanelWidget
                val form = scroll.content as WidgetContainer
                val range = form.children.getValue("range_input")
                val delay = form.children.getValue("delay_input")
                val toggle = form.children.getValue("real_shaping_toggle") as ToggleButtonWidget
                check(if (width == 640) delay.y == range.y && delay.x > range.x else delay.y > range.y)
                check(scroll.maxScroll > 0 && children.containsKey("scrollbar"))
                toggle.isChecked = true
                check(!range.isEnabled && !form.children.getValue("effect_button").isEnabled)
                check(form.children.getValue("template_input").isEnabled && toggle.isEnabled)
                toggle.isChecked = false
                check(range.isEnabled && form.children.getValue("effect_button").isEnabled)
            }

            DarkmatterCreationScreen().checkPanel(width, height, "darkmatter_creation") {
                val name = children.getValue("name") as TextInputWidget
                check(name.width > 0f && name.height > 0f && name.y >= 62f)
                val tabs = children.values.filterIsInstance<ButtonWidget>().filter { it.y == 33f }
                check(tabs.size == 5 && tabs.first().isSelected)
                val phase = tabs[2]
                checkNotNull(phase.onClickListener).onClick(phase)
                check(!name.isAttached())
            }
        }
    }

    private fun UiScreen.checkPanel(width: Int, height: Int, key: String, verify: WidgetContainer.() -> Unit) {
        try {
            init(width, height)
            val w = width.toFloat()
            val h = height.toFloat()
            root.measure(MeasureSpec(MeasureSpec.Mode.EXACTLY, w), MeasureSpec(MeasureSpec.Mode.EXACTLY, h))
            root.layout(0f, 0f, w, h)
            val panel = root.children.getValue(key) as WidgetContainer
            check(panel.isAttached() && panel.width > 0 && panel.height > 0)
            verify(panel)
        } finally {
            removed()
        }
        check(!root.isAttached())
    }

    private fun readMarker(mc: Minecraft) {
        val target = mc.gameRenderer.mainRenderTarget()
        val frame = step
        if (frame >= 5) Screenshot.takeScreenshot(target) { image ->
            image.use { it.writeToFile(Path.of("screen-$frame.png")) }
        }
        val device = RenderSystem.getDevice()
        val buffer =
            device.createBuffer({ "Addon screen marker" }, GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_MAP_READ, 4L)
        device.createCommandEncoder().copyTextureToBuffer(checkNotNull(target.colorTexture), buffer, 0, {
            buffer.use { it.map(true, false).use { mapped -> pixels += mapped.data().getInt(0) } }
        }, 0, 8, target.height - 9, 1, 1)
    }

    private companion object {
        const val GREEN = -0xff0100
        const val BLACK = -0x1000000
        const val WHITE = -1
    }
}
