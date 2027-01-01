package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.renderpearl.api.GpuFormat
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.render.RenderMode
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.widget.ScrollPanelWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.internal.client.terminal.ControlTerminalScreen
import org.academy.internal.common.network.ControlTerminalPackets.*
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.roundToInt

class ChoicesClientSmoke {
    private enum class Step(val offset: Int = -1, val hover: Int = -1) {
        FACTION, OPEN(0), TWO(2, 0), THREE(3, 1), LEAVE(16), END(146), SHORT(0), SHORT_END(34), FIT(0),
        DIMENSION, LIST(0), SELECT, REOPEN(0);

        val faction get() = this < DIMENSION
        val top
            get() = when {
                this == FIT -> 142
                faction -> 62
                else -> 56
            }
        val height
            get() = when {
                this == FIT -> 48
                faction -> 62
                else -> 75
            }
        val width get() = if (faction) 202 else 264
        val selected
            get() = when (this) {
                FIT, LIST -> 1
                REOPEN -> 3
                else -> 4
            }
    }

    private class Scene(val mode: RenderMode) : AutoCloseable {
        val context = UiContext().apply { renderMode = mode }
        val target = TextureTarget("Choices-$mode", WIDTH * SCALE, HEIGHT * SCALE, GpuFormat.RGBA8_UNORM, null)
        private val dimensions = List(12) { AcademyCraft.academy("zone_$it") }
        private fun state(mode: Mode, count: Int = 12) = State(
            mode, Ai.FACTION, 10, 10, false, false, false, dimensions[if (count == 2) 0 else 3].toString(),
            dimensions.take(count).map { it.toString() }, dimensions, dimensions[1], 1.0, 0.0, 0.0, 0.0, true
        )

        private fun screen(mode: Mode) = ControlTerminalScreen(state(mode)).apply { init(WIDTH, HEIGHT) }
        private var screen = screen(Mode.AI)
        val root get() = screen.root
        private val terminal get() = root.children.getValue("terminal") as WidgetContainer
        private val panel
            get() = (terminal.children.getValue("choices") as WidgetContainer)
                .children.values.filterIsInstance<ScrollPanelWidget>().single()

        private fun scroll(offset: Int) {
            panel.setScrollTarget(offset.toFloat())
            panel.scrollTo(0f, offset.toFloat())
        }

        private fun pressAndRebuild(y: Double) {
            val old = terminal
            root.dispatchEvent(MouseEvent.createMoveEvent(130.0, y))
            val press = MouseEvent.createPressEvent(130.0, y, MOUSE_BUTTON_LEFT)
            root.dispatchEvent(press)
            check(press.isConsumed && !old.isAttached() && terminal !== old) { "No rebuild after press at (130, $y)" }
            val release = MouseEvent.createReleaseEvent(0.0, 0.0, MOUSE_BUTTON_LEFT)
            root.dispatchEvent(release)
            check(release.isConsumed && root.focusedChild == null)
        }

        fun input(step: Step) {
            when (step) {
                Step.FACTION -> Unit
                Step.OPEN -> pressAndRebuild(133.0)
                Step.LIST, Step.REOPEN -> pressAndRebuild(47.0)
                Step.TWO -> {
                    root.dispatchEvent(MouseEvent.createMoveEvent(130.0, step.top + 13.5))
                    scroll(step.offset)
                }

                Step.THREE, Step.END, Step.SHORT_END -> scroll(step.offset)
                Step.LEAVE -> {
                    root.dispatchEvent(MouseEvent.createMoveEvent(0.0, 0.0))
                    scroll(step.offset)
                }

                Step.SHORT -> screen.update(state(Mode.AI, 5))
                Step.FIT -> screen.update(state(Mode.AI, 2))
                Step.DIMENSION -> {
                    screen.removed()
                    screen = screen(Mode.TELEPORT)
                }

                Step.SELECT -> {
                    val old = panel
                    pressAndRebuild(step.top + 3 * 16 + 8.0)
                    check(!old.isAttached() && root.rowCacheBudget.retainedBytes == 0L)
                }
            }
        }

        fun verify(step: Step, counts: Map<String, Long>) {
            if (step.offset < 0) {
                check("choices" !in terminal.children)
                if (step == Step.SELECT) {
                    val body = terminal.children.values.filterIsInstance<WidgetContainer>().single { container ->
                        container.children.values.filterIsInstance<WidgetContainer>().any {
                            (it.children["label"] as? TextWidget)?.text == "${dimensions[3]}  \u25be"
                        }
                    }
                    check(body.isAttached())
                }
                return
            }
            check(panel.getAbsoluteX() == LEFT.toFloat() && panel.getAbsoluteY() == step.top.toFloat())
            val barWidth = if (step == Step.FIT) 0f else 5f
            check(panel.height == step.height.toFloat() && panel.width == step.width - barWidth)
            check((panel.maxScroll == 0f) == (step == Step.FIT))
            check(panel.scrollY == step.offset.toFloat())
            val rows = (panel.content as WidgetContainer).children.values
            val hovered = rows.filter { it.isHovered }.map { it.name }
            val expectedHover = if (step.hover < 0) emptyList() else listOf("option${step.hover}")
            check(hovered == expectedHover) { "$step: hovered $hovered" }
            if (mode == RenderMode.NORMAL) {
                val expected = (step.offset + step.height + 15) / 16 - step.offset / 16
                check(counts["rowVisits"] == expected.toLong()) { "$step: expected $expected rows, got $counts" }
            }
        }

        override fun close() {
            screen.removed()
            context.close()
            UiContext.retire(target::destroyBuffers)
        }
    }

    private val mc = Minecraft.getInstance()
    private val logger = AcademyCraft.getLogger()
    private lateinit var samples: UiSampleWindow
    private val captures = mutableMapOf<Pair<Step, RenderMode>, IntArray>()
    private lateinit var scenes: List<Scene>
    private var first = 0L

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
        if (!::scenes.isInitialized) {
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/choices"))
            scenes = listOf(Scene(RenderMode.NORMAL), Scene(RenderMode.REFERENCE))
            first = UiFrame.currentFrameId
            samples = UiSampleWindow(first, Step.entries.size)
        }
        val index = (UiFrame.currentFrameId - first).toInt()
        check(index < 300) { "Choices smoke timed out: ${captures.size} readbacks" }
        if (index >= Step.entries.size) {
            if (captures.size != Step.entries.size * scenes.size) return
            val results = samples.samples()
            Files.newBufferedWriter(Path.of("choices.json")).use { Gson().toJson(results, it) }
            check(results.size == captures.size)
            Step.entries.forEach(::verifyPixels)
            logger.info("UI_CHOICES_SMOKE_PASSED first={} readbacks={}", first, captures.size)
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }
        val step = Step.entries[index]
        for (scene in scenes) {
            val target = scene.target
            val key =
                UiSampleWindow.Root("choices", scene.mode.name, if (step.faction) 1 else 2, 0, 0, output = step.name)
            samples.record(UiFrame.currentFrameId, key) {
                if (step != Step.FACTION) measure(Stage.INPUT) { scene.input(step) }
                val packet = checkNotNull(
                    scene.context.record(
                        scene.root, 0.0, 0.0, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), SCALE.toFloat(),
                        target.width, target.height, surfaceId = key.surfaceId, rootId = key.rootId
                    )
                )
                check(scene.context.submit(target, true, packet) == UploadResult.CONSUMED)
                scene.verify(step, counters)
            }
            readUiPixels(target, target.width, target.height) { image ->
                check(captures.put(step to scene.mode, image.pixels) == null)
                if (scene.mode == RenderMode.NORMAL) image.writeToFile(Path.of("$step.png"))
            }
        }
        if (step == Step.entries.last()) scenes.forEach(Scene::close)
    }

    private fun verifyPixels(step: Step) {
        val width = WIDTH * SCALE
        val actual = captures.getValue(step to RenderMode.NORMAL)
        val expected = captures.getValue(step to RenderMode.REFERENCE)
        val diff = actual.indices.firstOrNull { actual[it] != expected[it] }
        if (diff != null) {
            NativeImage(width, HEIGHT * SCALE, false).use { image ->
                for (i in actual.indices) image.setPixel(
                    i % width,
                    i / width,
                    if (actual[i] == expected[i]) 0 else -65536
                )
                image.writeToFile(Path.of("$step-diff.png"))
            }
            error("$step (${diff % width},${diff / width}): ${expected[diff].toHexString()} != ${actual[diff].toHexString()}")
        }
        if (step.offset < 0) return
        val closed = when (step) {
            Step.LIST -> Step.DIMENSION
            Step.REOPEN -> Step.SELECT
            else -> Step.FACTION
        }
        val background = captures.getValue(closed to RenderMode.NORMAL)
        val top = step.top * SCALE
        val bottom = top + step.height * SCALE
        for (y in top - 1..bottom) {
            val row = (y - top + step.offset * SCALE) / (16 * SCALE)
            val alpha = when (row) {
                step.hover -> 80
                step.selected -> 98
                else -> 40
            }
            val from = LEFT * SCALE
            val right = from + step.width * SCALE
            for (x in from - 1..right) {
                val i = y * width + x
                val color = when {
                    x !in from until right || y !in top until bottom -> background[i]
                    x < from + SCALE * 3 -> rowColor(alpha)
                    else -> continue
                }
                check(actual[i] == color) {
                    "$step ($x,$y) row $row: expected ${color.toHexString()}, got ${actual[i].toHexString()}"
                }
            }
        }
    }

    private fun rowColor(alpha: Int): Int {
        fun channel(base: Int) = (alpha + base * (255 - alpha) / 255f).roundToInt()
        return -0x1000000 or (channel(24) shl 16) or (channel(25) shl 8) or channel(27)
    }

    private companion object {
        const val WIDTH = 400
        const val HEIGHT = 208
        const val SCALE = 2
        const val LEFT = 120
    }
}
