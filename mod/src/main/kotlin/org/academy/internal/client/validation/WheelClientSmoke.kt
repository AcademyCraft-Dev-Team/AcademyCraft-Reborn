package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.renderpearl.api.GpuFormat
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.client.gui.command.ImageDrawCommand
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.RenderMode
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.widget.AbstractWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.WheelPickerWidget
import org.academy.api.client.hud.ability.SelectedSkillKey
import org.academy.api.client.hud.ability.SkillWheelWidget
import org.academy.internal.client.hud.ability.AbilityInfoHud
import org.academy.internal.common.ability.AbilityCategories
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

class WheelClientSmoke {
    private enum class Step(val recordings: Int = 0) {
        FIRST(2), STILL, RECOLOR(1), HALF, SOLID, FADED, MOVING, SELECTED, REBUILT
    }

    private class Row(red: Boolean) : FrameLayoutWidget() {
        var recordings = 0

        init {
            background = ColorDrawable(if (red) 0xffff0000.toInt() else 0xff00ff00.toInt())
        }

        override fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
            setMeasuredDimension(80f, 16f)
        }

        override fun drawLocal(context: Canvas) {
            recordings++
            super.drawLocal(context)
        }
    }

    private class Scene(val mode: RenderMode) {
        private val context = UiContext().apply { renderMode = mode }
        private val skills = AbilitySystemClient.getCategorySkillInfos(AbilityCategories.ELECTROMASTER.get()).take(3)
        private var active = skills.take(2)
        private val rows = SkillWheelWidget({ listOf(true, false) }, { false }, ::Row)
        private val hud = SkillWheelWidget({ active }, { false }, AbilityInfoHud::createSkillItem)
        private val key = SelectedSkillKey { hud.selectedSkillInfo }
        private val selected = mutableListOf<Int>()
        private val oldRows = mutableListOf<AbstractWidget>()
        val iconEnds = mutableListOf<Int>()
        private var oldUpdates = 0
        private var detachedAt = 0
        private val colors = target(96)
        private val labels = target(192)

        init {
            check(skills.size == 3)
            for (wheel in listOf(rows, hud)) {
                wheel.isCyclic = true
                wheel.isCurtain = wheel === rows
                wheel.visibleItemCount = 7
                wheel.setItemHeight(18f)
                wheel.dispatchAttached()
            }
            hud.setOnItemSelectedListener { _, _, position -> selected.add(position) }
        }

        private fun target(width: Int) =
            TextureTarget("Wheel-$mode-$width", width * 2, 256, GpuFormat.RGBA8_UNORM, null)

        fun ready(step: Step): Boolean = when (step) {
            Step.FIRST -> listOf(
                rows,
                hud
            ).all { it.children.size == 2 && it.children.values.all { row -> row.alpha == 1f } }

            Step.SELECTED -> hud.selectedPosition == 1
            Step.REBUILT -> hud.children.size == 1 && hud.children.values.single().alpha == 1f
            else -> true
        }

        fun draw(step: Step, recorder: UiSampleWindow.Recorder): TextureTarget {
            val wheel: WheelPickerWidget = if (step < Step.SOLID) rows else hud
            val target = if (wheel === rows) colors else labels
            val a = rows.children.getValue("skill_0") as Row
            val b = rows.children.getValue("skill_1") as Row
            val before = a.recordings + b.recordings
            when (step) {
                Step.FIRST -> {
                    oldRows.addAll(hud.children.values.filterIsInstance<AbstractWidget>())
                    check(oldRows.size == 2)
                    oldRows.forEach { it.setFrameUpdate { oldUpdates++; true } }
                }

                Step.RECOLOR -> b.background = ColorDrawable(0xff0000ff.toInt())
                Step.HALF -> a.alpha = 0.5f
                Step.SOLID -> hud.isAtmospheric = false
                Step.FADED -> hud.isAtmospheric = true
                Step.MOVING -> {
                    check(hud.scrollOffset > -18f && hud.scrollOffset < 0f && hud.selectedPosition == 0)
                    check(key.target(InputConstants.PRESS) === skills[1])
                }

                Step.SELECTED -> check(selected == listOf(1) && hud.scrollOffset == 0f)
                Step.REBUILT -> {
                    check(oldRows.none { it.isAttached() } && oldUpdates == detachedAt && oldUpdates > 0)
                    check(hud.selectedSkillInfo === skills[2])
                    check(key.target(InputConstants.RELEASE) === skills[1])
                    check(key.target(InputConstants.RELEASE) == null)
                }

                else -> Unit
            }
            val packet = checkNotNull(
                context.record(
                    wheel,
                    0.0,
                    0.0,
                    0f,
                    target.width / 2f,
                    128f,
                    2f,
                    target.width,
                    target.height
                )
            )
            if (step == Step.SOLID) {
                for (op in packet.commands) {
                    if (op.command !is ImageDrawCommand) continue
                    val pose = op.pose.pose()
                    if (pose.m31() in 0f..128f) iconEnds.add(((pose.m30() + pose.m00() * 17f) * 2).toInt())
                }
                check(iconEnds.size == 7) { "Missing icons: $iconEnds" }
            }
            check(context.submit(target, true, packet) == UploadResult.CONSUMED)
            if (wheel === rows) {
                val added = a.recordings + b.recordings - before
                recorder.count("rowRecordings", added.toLong())
                check(added == if (mode == RenderMode.NORMAL) step.recordings else 11) { "$mode $step recordings=$added" }
            }
            recorder.count("offsetMilliPx", (wheel.scrollOffset * 1000).toLong())
            recorder.count("selected", wheel.selectedPosition.toLong())
            recorder.count("notifications", selected.size.toLong())
            if (step == Step.FADED) hud.scrollByItems(1)
            if (step == Step.SELECTED) {
                hud.scrollByItems(1)
                check(hud.selectedSkillInfo === skills[0])
                detachedAt = oldUpdates
                active = skills.takeLast(1)
            }
            return target
        }

        fun close() {
            rows.dispatchDetached()
            hud.dispatchDetached()
            context.close()
            UiContext.retire(colors::destroyBuffers)
            UiContext.retire(labels::destroyBuffers)
        }
    }

    private lateinit var scenes: List<Scene>
    private val samples = mutableListOf<UiSampleWindow.Sample>()
    private val pixels = mutableMapOf<Pair<Step, RenderMode>, IntArray>()
    private var first = 0L
    private var index = 0

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        val mc = Minecraft.getInstance()
        if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
        if (!::scenes.isInitialized) {
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/wheel"))
            first = UiFrame.currentFrameId
            scenes = listOf(Scene(RenderMode.NORMAL), Scene(RenderMode.REFERENCE))
            return
        }
        check(UiFrame.currentFrameId - first < 1200) { "Wheel timeout: $index ${pixels.size}" }
        val step = Step.entries.getOrNull(index)
        if (step == null) {
            if (pixels.size != index * scenes.size) return
            Files.newBufferedWriter(Path.of("wheel.json")).use { Gson().toJson(samples, it) }
            verify()
            AcademyCraft.getLogger().info("UI_WHEEL_SMOKE_PASSED first={} readbacks={}", first, pixels.size)
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }
        if (scenes.any { !it.ready(step) }) return
        val window = UiSampleWindow(UiFrame.currentFrameId, 1, traceDraws = true)
        for (scene in scenes) {
            val hud = step >= Step.SOLID
            val key = UiSampleWindow.Root(
                "wheel",
                scene.mode.name,
                if (hud) 2 else 1,
                if (hud) 1 else 0,
                0,
                output = step.name
            )
            window.record(UiFrame.currentFrameId, key) {
                val target = scene.draw(step, this)
                readUiPixels(target, target.width, target.height) { image ->
                    check(pixels.put(step to scene.mode, image.pixels) == null)
                    if (scene.mode == RenderMode.NORMAL) image.writeToFile(Path.of("$step.png"))
                }
            }
        }
        samples.addAll(window.samples())
        if (++index == Step.entries.size) scenes.forEach(Scene::close)
    }

    private fun verify() {
        fun image(step: Step) = pixels.getValue(step to RenderMode.NORMAL)
        for (step in Step.entries) {
            val actual = image(step)
            val reference = pixels.getValue(step to RenderMode.REFERENCE)
            val width = actual.size / 256
            val diff = actual.indices.firstOrNull { actual[it] != reference[it] }
            check(diff == null) { "$step (${diff!! % width},${diff / width}) ${reference[diff].toHexString()} != ${actual[diff].toHexString()}" }
            if (step >= Step.SOLID) continue
            val alphas =
                if (step == Step.HALF) listOf(38, 25, 153, 127, 153, 25, 38) else listOf(38, 50, 153, 255, 153, 50, 38)
            for ((row, alpha) in alphas.withIndex()) {
                val y = 20 + 36 * row
                val shift = if (row % 2 == 1) 16 else if (step >= Step.RECOLOR) 0 else 8
                val value = if (row == 3) (alpha * 4 + 2) / 5 else alpha
                val expected = ((value shl 24) or (value shl shift)) + if (row == 3) 0x33333333 else 0
                val pixel = actual[y * width + 96]
                check(pixel == expected) { "$step row $row ${expected.toHexString()} != ${pixel.toHexString()}" }
            }
            for (y in 0 until 256) {
                val edge = actual[y * width + width - 1]
                check(edge == if (y in 110..145) 0x33333333 else 0) { "$step curtain y=$y ${edge.toHexString()}" }
            }
        }
        val solid = image(Step.SOLID)
        val faded = image(Step.FADED)
        for ((row, fade) in listOf(0.15f, 0.2f, 0.6f, 1f, 0.6f, 0.2f, 0.15f).withIndex()) {
            val y = 20 + row * 36
            val visible = IntArray(3)
            for (i in (y - 18) * 384 until (y + 18) * 384) {
                val alpha = solid[i] ushr 24
                val part = when {
                    i % 384 < scenes.first().iconEnds[row] -> 0
                    i / 384 < y + 4 -> 1
                    else -> 2
                }
                if (alpha > 0) visible[part]++
                check(abs((faded[i] ushr 24) - alpha * fade) <= 2f) { "row $row (${i % 384},${i / 384}) $alpha * $fade != ${faded[i] ushr 24}" }
            }
            check(visible.all { it > 0 }) { "row $row icon/name/binding=${visible.toList()}" }
        }
    }
}
