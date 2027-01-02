package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT
import com.mojang.renderpearl.api.GpuFormat
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.RenderMode
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.msdf.MsdfGlyphCache
import org.academy.api.client.gui.text.shape.CaretGeometry
import org.academy.api.client.gui.text.shape.ShapingCache
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.TextInputWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.hud.terminal.TerminalCursor
import org.academy.api.client.render.Render
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class TextClientSmoke {
    private enum class Step(val degrees: Int = 0, val mirror: Boolean = false) {
        PLAIN, REPEAT, CURSOR_LEFT, CURSOR_RIGHT, ONE, TWO, THREE, FULL, SHIFT, FADE, CLIP,
        DIAGONAL(45), TURN(90), MIRROR(mirror = true),
        INPUT, SELECT, SELECT_DIAGONAL(45), SELECT_TURN(90), SELECT_MIRROR(mirror = true);

        fun transform(x: Double, y: Double, inverse: Boolean = false): Pair<Double, Double> {
            val angle = Math.toRadians(if (inverse) -degrees.toDouble() else degrees.toDouble())
            val dx = if (mirror) 32 - x else x - 32
            val dy = y - 32
            return 32 + dx * cos(angle) - dy * sin(angle) to 32 + dx * sin(angle) + dy * cos(angle)
        }
    }

    private class Root(val mode: RenderMode, val scale: Int) : AutoCloseable {
        val context = UiContext().apply { renderMode = mode }
        val target = TextureTarget("Text-$scale-$mode", 64 * scale, 64 * scale, GpuFormat.RGBA8_UNORM, null)
        val label = TextWidget(TEXT).apply {
            textSize = SIZE
            layoutParams = params()
        }
        val input = TextInputWidget(50).apply {
            textSize = SIZE
            text = TEXT
            background = null
            layoutParams = params()
        }
        val tree = FrameLayoutWidget().apply {
            addChild("text", label)
            dispatchAttached()
        }

        fun prepare(step: Step) {
            if (step == Step.INPUT) tree.replaceChild("text", input)
            val widget = if (step >= Step.INPUT) input else label
            widget.rotation = step.degrees.toFloat()
            widget.scaleX = if (step.mirror) -1f else 1f
            if (step >= Step.SELECT) {
                val (x, y) = step.transform(12 + caret(1), 30.0)
                val (u, v) = step.transform(12 + caret(3), 30.0)
                tree.dispatchEvent(MouseEvent.createPressEvent(x, y, MOUSE_BUTTON_LEFT))
                tree.dispatchEvent(MouseEvent.createDragEvent(u, v, MOUSE_BUTTON_LEFT, u - x, v - y))
                tree.dispatchEvent(MouseEvent.createReleaseEvent(u, v, MOUSE_BUTTON_LEFT))
                tree.dispatchEvent(MouseEvent.createDragEvent(x, y, MOUSE_BUTTON_LEFT, x - u, y - v))
                check(input.isFocused) { "$step: input did not receive focus" }
            } else if (step < Step.INPUT) {
                label.revealCodeUnits = visible(step)
                label.translationX = if (step == Step.SHIFT) 0.5f / scale else 0f
                label.revealX = if (step == Step.CLIP) 0.5f else 1f
                label.fadeViewportWidth = ShapingCache.blob(TEXT, SIZE).width
                label.fadeLength = if (step == Step.FADE) 10f else 0f
                label.fadeLeftStrength = 1f
                label.fadeRightStrength = 1f
            }
        }

        override fun close() {
            tree.dispatchDetached()
            context.close()
            UiContext.retire(target::destroyBuffers)
        }
    }

    private val mc = Minecraft.getInstance()
    private val samples = mutableMapOf<String, UiSampleWindow.Sample>()
    private val captures = mutableMapOf<String, IntArray>()
    private var roots = emptyList<Root>()
    private var frames = 0
    private var index = 0

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
        check(++frames < 1200) { "Text timeout: $index, ${captures.size} readbacks" }
        if (frames == 1) {
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/text"))
            for (char in TEXT) MsdfGlyphCache.of(FontRepository.getFont(char.code)).getGlyph(char.code)
            return
        }
        if (index == scales.size * Step.entries.size) {
            if (captures.size != samples.size) return
            Files.newBufferedWriter(Path.of("text.json")).use { Gson().toJson(samples, it) }
            for (scale in scales) verify(scale)
            AcademyCraft.getLogger().info("UI_TEXT_SMOKE_PASSED steps={} readbacks={}", index, captures.size)
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }
        if (index == 0 && TEXT.any {
                val font = FontRepository.getFont(it.code)
                !MsdfGlyphCache.of(font).isReady(font.glyphIndex(it.code))
            }) return
        val step = Step.entries[index % Step.entries.size]
        val scale = scales[index / Step.entries.size]
        if (step == Step.PLAIN) roots = listOf(Root(RenderMode.NORMAL, scale), Root(RenderMode.REFERENCE, scale))
        val cursor = when (step) {
            Step.CURSOR_LEFT -> TerminalCursor(8.0, 8.0)
            Step.CURSOR_RIGHT -> TerminalCursor(56.0, 8.0)
            else -> null
        }
        val frame = UiFrame.currentFrameId
        val window = UiSampleWindow(frame, 1)
        for (root in roots) {
            val key = "$scale-$step-${root.mode}"
            root.prepare(step)
            val target = root.target
            window.record(frame, UiSampleWindow.Root("text", "${root.scale}-${root.mode}", 1, 0, 0, output = key)) {
                onDraw = { call ->
                    if (call.pipeline === Render.RenderPipelines.BITMAP_TEXT || call.pipeline === Render.RenderPipelines.MSDF_TEXT) {
                        check((call.pipeline === Render.RenderPipelines.BITMAP_TEXT) == (scale == 2)) { key }
                        count("glyphInstances", call.instanceCount.toLong())
                        count("glyphMeshBytes", call.vertexSlices.sumOf { it.length() })
                    }
                }
                val packet = checkNotNull(
                    root.context.record(
                    root.tree,
                    0.0,
                    0.0,
                    0f,
                    64f,
                    64f,
                    scale.toFloat(),
                    target.width,
                    target.height,
                    surfaceId = "text",
                    rootId = "${root.scale}-${root.mode}",
                    overlay = cursor?.let { it::appendTo }
                ))
                check(root.context.submit(target, true, packet) == UploadResult.CONSUMED)
                if (cursor != null) {
                    val reused = counters.getOrDefault("batchPlanReused", 0L)
                    check(if (root.mode == RenderMode.NORMAL) reused > 0 else reused == 0L) { "$key: $counters" }
                }
                val instances = counters.getValue("glyphInstances")
                check(if (step == Step.CLIP) instances in 3L..4L else instances == visible(step).toLong()) { "$key: $counters" }
            }
            readUiPixels(target, target.width, target.height) { image ->
                check(captures.put(key, image.pixels) == null)
                image.writeToFile(Path.of("$key.png"))
            }
        }
        for (sample in window.samples()) samples[sample.root.output] = sample
        if (step == Step.entries.last()) roots.forEach(Root::close)
        index++
    }

    private fun verify(scale: Int) {
        val side = 64 * scale
        fun pixels(step: Step) = captures.getValue("$scale-$step-NORMAL")
        val plain = pixels(Step.PLAIN)
        val shifts = TEXT.indices.map { unit ->
            val left = (12 + caret(unit)) * scale
            val right = (12 + caret(unit + 1)) * scale
            fun center(data: IntArray): Double {
                var mass = 0L
                var moment = 0L
                for (i in data.indices) {
                    val x = i % side
                    if (x + 0.5 !in left..<right) continue
                    val alpha = data[i] ushr 24
                    mass += alpha
                    moment += x * alpha
                }
                return moment.toDouble() / mass
            }
            center(pixels(Step.SHIFT)) - center(plain)
        }
        check(shifts.all { it in 0.15..0.85 } && abs(shifts.average() - 0.5) < 0.15) { "$scale: shifts=$shifts" }
        for (step in Step.entries) {
            val actual = pixels(step)
            val reference = captures.getValue("$scale-$step-REFERENCE")
            val diff = actual.indices.firstOrNull { actual[it] != reference[it] }
            if (diff != null) error(
                "$scale-$step at (${diff % side},${diff / side}): " +
                        "${actual[diff].toHexString()} != ${reference[diff].toHexString()}"
            )
            check(actual.any { it ushr 24 > 128 }) { "$scale-$step: blank" }
            when (step) {
                Step.REPEAT, Step.FULL, Step.INPUT -> check(actual.contentEquals(plain)) { "$scale-$step" }
                Step.CURSOR_LEFT, Step.CURSOR_RIGHT -> {
                    val x = (if (step == Step.CURSOR_LEFT) 8 else 56) * scale
                    val y = 8 * scale
                    check(actual[y * side + x] == -1) { "$scale-$step: missing cursor" }
                    check(actual.indices.all { i ->
                        abs(i % side - x) <= 2 * scale && abs(i / side - y) <= 2 * scale || actual[i] == plain[i]
                    }) { "$scale-$step: unexpected change outside cursor" }
                }

                Step.ONE, Step.TWO, Step.THREE -> {
                    val next = pixels(Step.entries[step.ordinal + 1])
                    check(actual.indices.all { actual[it] == 0 || actual[it] == next[it] }) { "$scale-$step: prefix" }
                    check(actual.indices.count { actual[it] == 0 && next[it] != 0 } > 20)
                }

                Step.CLIP -> check(actual.indices.all {
                    actual[it] == if (it % side in 22 * scale until 42 * scale) plain[it] else 0
                }) { "$scale: clip" }

                Step.FADE -> {
                    check(actual.indices.all { actual[it] ushr 24 <= plain[it] ushr 24 })
                    for (half in 0..1) check(actual.indices.count {
                        it % side / (side / 2) == half && (actual[it] ushr 24) + 20 < plain[it] ushr 24
                    } > 20) { "$scale: fade $half" }
                }

                Step.DIAGONAL, Step.TURN, Step.MIRROR -> verifyTransform(scale, step, plain, actual)
                Step.SELECT, Step.SELECT_TURN, Step.SELECT_DIAGONAL, Step.SELECT_MIRROR -> verifySelection(
                    scale,
                    step,
                    actual
                )

                else -> Unit
            }
        }
        AcademyCraft.getLogger()
            .info("UI_TEXT scale={} shifts={} runs={}", scale, shifts, ShapingCache.blob(TEXT, SIZE).runs.size)
    }

    private fun verifyTransform(scale: Int, step: Step, plain: IntArray, actual: IntArray) {
        val side = 64 * scale
        var error = 0L
        for (i in actual.indices) {
            val (x, y) = step.transform((i % side + 0.5) / scale, (i / side + 0.5) / scale, true)
            val expected =
                if (x in 0.0..<64.0 && y in 0.0..<64.0) plain[(y * scale).toInt() * side + (x * scale).toInt()] else 0
            error += abs((actual[i] ushr 24) - (expected ushr 24))
        }
        val ratio = error.toDouble() / plain.sumOf { it ushr 24 }
        check(ratio < if (step == Step.DIAGONAL) 0.25 else 0.01) { "$scale-$step: alpha error=$ratio" }
    }

    private fun verifySelection(scale: Int, step: Step, actual: IntArray) {
        val side = 64 * scale
        val line = ShapingCache.blob(TEXT, SIZE).lines.single()
        val left = 12 + caret(1)
        val right = 12 + caret(3)
        val top = 24 + line.baselineY - line.ascent
        val bottom = 24 + line.baselineY + line.descent
        var caretPixels = 0
        for (i in actual.indices) {
            val (x, y) = step.transform((i % side + 0.5) / scale, (i / side + 0.5) / scale, true)
            if (minOf(abs(x - left), abs(x - right), abs(y - top), abs(y - bottom)) < 0.01) continue
            val blue = (actual[i] and 255) - (actual[i] shr 16 and 255) > 30
            check(blue == (x in left..right && y >= top && y < bottom)) { "$scale-$step: selection at $x,$y" }
            if (x > right && x < right + 0.49 && y >= top && y < bottom) {
                check(actual[i] == -1) { "$scale-$step: caret at $x,$y" }
                caretPixels++
            }
        }
        check(caretPixels > 5) { "$scale-$step: missing caret" }
    }

    private companion object {
        const val TEXT = "H中O文"
        const val SIZE = 10f
        val scales = listOf(2, 4)
        fun params() = FrameLayoutWidget.LayoutParams().size(40f, 16f).margin(12f, 24f, 0f, 0f)
        fun visible(step: Step) = if (step in Step.ONE..Step.THREE) step.ordinal - Step.ONE.ordinal + 1 else TEXT.length
        fun caret(unit: Int): Double {
            val blob = ShapingCache.blob(TEXT, SIZE)
            return CaretGeometry.caretX(blob, blob.lines.single(), unit).toDouble()
        }
    }
}
