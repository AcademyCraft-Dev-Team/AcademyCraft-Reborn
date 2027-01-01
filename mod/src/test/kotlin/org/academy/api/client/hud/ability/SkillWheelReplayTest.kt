package org.academy.api.client.hud.ability

import com.mojang.blaze3d.platform.InputConstants
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiClock
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.layoutIfDirty
import org.academy.api.client.gui.render.quads
import org.academy.api.client.gui.text.record.TextBlobRecord
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.TextWidget
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SkillWheelReplayTest {
    private class Row(skill: String) : FrameLayoutWidget() {
        var recordings = 0
        var updates = 0

        init {
            background = ColorDrawable(if (skill == "A") 0xffff0000.toInt() else 0xff00ff00.toInt())
            setFrameUpdate { updates++; true }
        }

        override fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
            setMeasuredDimension(80f, 16f)
        }

        override fun drawLocal(context: Canvas) {
            recordings++
            super.drawLocal(context)
        }
    }

    private fun wheel(skills: () -> List<String>) = SkillWheelWidget(skills, { false }, ::Row).apply {
        isCyclic = true
        isCurtain = true
        visibleItemCount = 7
        setItemHeight(18f)
        dispatchAttached()
    }

    private fun tick(ms: Long) = UiClock.at(ms * 1_000_000) { UiFrame.onGameFrame() }

    @Test
    fun `R15 each placement keeps its opacity and geometry when only one row is changed`() {
        FrameReplay().use {
            val wheel = wheel { listOf("A", "B") }
            try {
                tick(0)
                tick(1)
                tick(301)
                wheel.layoutIfDirty(96f, 128f)
                val a = wheel.children.getValue("skill_0") as Row
                val b = wheel.children.getValue("skill_1") as Row
                val recordings = mutableListOf<Int>()
                repeat(4) { frame ->
                    if (frame == 2) b.background = ColorDrawable(0xff0000ff.toInt())
                    if (frame == 3) a.alpha = 0.5f
                    val before = a.recordings + b.recordings
                    val quads = Canvas().also(wheel::render).quads()
                    recordings.add(a.recordings + b.recordings - before)
                    assertEquals(8, quads.size)
                    for ((index, quad) in quads.take(7).withIndex()) {
                        val data = ByteBuffer.wrap(quad).order(ByteOrder.nativeOrder())
                        assertEquals(10f + 18f * index, (data.getFloat(4) + data.getFloat(20)) / 2f, 0.001f)
                        val channel = if (index % 2 == 1) 12 else if (frame >= 2) 14 else 13
                        assertEquals(255, quad[channel].toInt() and 255)
                    }
                    val fade = if (frame == 3) listOf(38, 25, 153, 127, 153, 25, 38, 51)
                    else listOf(38, 50, 153, 255, 153, 50, 38, 51)
                    assertEquals(fade, quads.map { it[15].toInt() and 255 })
                }
                assertEquals(listOf(2, 0, 1, 0), recordings)
            } finally {
                wheel.dispatchDetached()
            }
        }
    }

    @Test
    fun `HUD samples after updates and releases the skill pressed during scrolling even after rebuilding`() {
        for (draws in 0..2) FrameReplay().use {
            var skills = listOf("A", "B")
            val offsets = mutableListOf<Float>()
            lateinit var wheel: SkillWheelWidget<String>
            UiFrame.afterUpdate {
                wheel.layoutIfDirty(96f, 128f)
                offsets.add(wheel.scrollOffset)
                repeat(draws) { wheel.render(Canvas()) }
            }
            wheel = wheel { skills }
            try {
                val key = SelectedSkillKey { wheel.selectedSkillInfo }
                val selected = mutableListOf<Int>()
                wheel.setOnItemSelectedListener { _, _, position -> selected.add(position) }
                tick(0)
                val a = wheel.children.getValue("skill_0") as Row
                wheel.scrollByItems(1)
                assertEquals("B", key.target(InputConstants.PRESS))
                assertEquals(0, wheel.selectedPosition)
                tick(100)
                assertEquals(-11.378f, offsets.last(), 0.001f)
                tick(1000)
                assertEquals(listOf(1), selected)
                assertEquals(0f, offsets.last())
                assertEquals(1, wheel.selectedPosition)
                assertEquals(2, a.updates)
                wheel.scrollByItems(1)
                assertEquals("A", wheel.selectedSkillInfo)
                skills = listOf("C")
                tick(1100)
                tick(1200)
                assertEquals("C", wheel.selectedSkillInfo)
                assertEquals("B", key.target(InputConstants.RELEASE))
                assertNull(key.target(InputConstants.RELEASE))
                assertFalse(a.isAttached())
                assertEquals(2, a.updates)
            } finally {
                wheel.dispatchDetached()
            }
        }
    }

    @Test
    fun `wheel labels use one local record for all scales and entrance alpha`() {
        FrameReplay().use {
            val wheel = SkillWheelWidget({ listOf("A", "B") }, { false }, ::TextWidget).apply {
                isCyclic = true
                setItemHeight(18f)
                dispatchAttached()
            }
            try {
                tick(0)
                tick(1)
                tick(101)
                wheel.layoutIfDirty(96f, 128f)
                fun labels() =
                    Canvas().also(wheel::render).commands.filter { (it.command as TextBlobRecord).text == "A" }

                val entering = labels()
                assertEquals(5, entering.size)
                assertTrue(entering.all { it.command === entering.first().command })
                assertEquals(0.75f, entering[2].alphaMul, 0.0001f)
                assertEquals(0.15f, entering[1].alphaMul, 0.0001f)
                assertEquals(0.86f, entering[1].pose.pose().m00(), 0.0001f)
                tick(301)
                val ready = labels()
                assertSame(entering.first().command, ready.first().command)
                assertEquals(1f, ready[2].alphaMul)
                assertEquals(0.75f, entering[2].alphaMul, 0.0001f)
            } finally {
                wheel.dispatchDetached()
            }
        }
    }
}
