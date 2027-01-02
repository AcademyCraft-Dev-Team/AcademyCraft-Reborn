package org.academy.api.client.gui.frame

import org.academy.api.client.gui.animation.ValueAnimator
import org.academy.api.client.gui.frame.FrameSlot.Outcome
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.quads
import org.academy.api.client.gui.state.UiState
import org.academy.api.client.gui.state.bindState
import org.academy.api.client.gui.widget.AbstractWidget
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.TextInputWidget
import org.academy.api.client.util.Chase
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class FrameReplayTest {
    @Test
    fun `frame step limit covers the delay and survives pause and restart without slowing other animations`() =
        FrameReplay().use { driver ->
            val limited = ValueAnimator.ofFloat(0f, 1f).setDuration(100).setStartDelay(30)
            limited.maxFrameStepMillis = 50
            val normal = ValueAnimator.ofFloat(0f, 1f).setDuration(100)
            driver.a.startPlacementAnimation(limited)
            driver.b.startPlacementAnimation(normal)
            driver.frame(0)
            driver.frame(400)
            assertEquals(1f, normal.animatedValue)
            assertEquals(0.2f, limited.animatedValue)
            limited.pause()
            driver.frame(410)
            limited.resume()
            driver.frame(900)
            assertEquals(0.3f, limited.animatedValue)
            driver.frame(980)
            assertEquals(0.8f, limited.animatedValue)
            driver.frame(1000)
            assertFalse(limited.isRunning)
            driver.a.startPlacementAnimation(limited)
            driver.frame(1500)
            driver.frame(1540)
            assertEquals(0.1f, limited.animatedValue)
        }

    @Test
    fun `desktop frames advance animators once before recording even without drawing`() = FrameReplay().use {
        val values = mutableListOf<Float>()
        val animation = ValueAnimator.ofFloat(0f, 1f).setDuration(100)
        animation.start()
        UiFrame.afterUpdate { values.add(animation.animatedValue) }
        for (time in listOf(0L, 50L, 100L)) UiClock.at(time * 1_000_000) { UiFrame.onFrame() }
        assertEquals(listOf(0f, 0.5f, 1f), values)
        assertFalse(animation.isRunning)
    }

    @Test
    fun `frame id advances once per update and resets with the frame registry`() {
        UiFrame.clear()
        assertEquals(0L, UiFrame.currentFrameId)
        UiFrame.onFrame()
        assertEquals(1L, UiFrame.currentFrameId)
        UiFrame.onGameFrame()
        assertEquals(2L, UiFrame.currentFrameId)
        UiFrame.clear()
        assertEquals(0L, UiFrame.currentFrameId)
    }

    @Test
    fun `replacement consumption and generation change settle each packet once`() {
        val released = mutableListOf<String>()
        val drawn = mutableListOf<String>()
        val slot = FrameSlot<String> { released.add(it) }
        slot.publish(1, "p")
        slot.publish(1, "q")
        assertTrue(slot.consume(1) {
            assertEquals(1, slot.outstanding)
            drawn.add(it)
        })
        assertFalse(slot.consume(1) { drawn.add(it) })
        slot.publish(1, "r")
        assertFalse(slot.consume(2) { drawn.add(it) })
        assertEquals(listOf("q"), drawn)
        assertEquals(listOf("p", "q", "r"), released)
        assertEquals(3, slot.published)
        assertEquals(listOf(Outcome.REPLACED, Outcome.CONSUMED, Outcome.STALE), slot.outcomes)
        assertEquals(0, slot.outstanding)
    }

    @Test
    fun `failure and close settle once even with a new empty packet in the slot`() {
        val released = mutableListOf<String>()
        val slot = FrameSlot<String> { released.add(it) }
        slot.publish(1, "fault")
        assertThrows<IllegalStateException> {
            slot.consume(1) {
                slot.publish(2, "")
                error("submit")
            }
        }
        slot.discard()
        slot.discard()
        assertEquals(listOf("fault", ""), released)
        assertEquals(listOf(Outcome.FAILED, Outcome.CLOSED), slot.outcomes)
        assertEquals(0, slot.outstanding)
    }

    @Test
    fun `two extractions and repeated consumption advance animation callbacks and cursor once`() {
        fun replay() = FrameReplay().use { driver ->
            val input = TextInputWidget(50)
            val anim = ValueAnimator.ofFloat(0f, 1f).setDuration(1000)
            val ticks = mutableListOf<Pair<Long, Float>>()
            driver.a.addChild("input", input)
            driver.a.setFrameUpdate {
                ticks.add(UiClock.millis() to Chase.deltaMillis())
                true
            }
            driver.a.startAnimation(anim)
            val counts = listOf(0L, 499L, 500L, 1000L).map { ms ->
                driver.frame(ms, before = { input.isFocused = true }).also {
                    assertEquals(ms / 1000f, anim.animatedValue, 0.0001f)
                }
            }
            assertEquals(listOf(0L to 0f, 499L to 499f, 500L to 1f, 1000L to 500f), ticks)
            assertEquals(listOf(2, 2, 1, 2), counts.map { it[0] })
            assertEquals(listOf(0, 0, 0, 0), counts.map { it[1] })
            assertTrue(driver.slots.values.all { it.published == 4 && it.outstanding == 0 })
            counts to ticks
        }
        assertEquals(replay(), replay())
    }

    @Test
    fun `R12 callback replacement survives old callback returning false`() = FrameReplay().use { driver ->
        val log = mutableListOf<String>()
        driver.a.setFrameUpdate {
            log.add("A")
            driver.a.setFrameUpdate { log.add("B"); true }
            false
        }
        driver.frame(0)
        assertEquals(listOf("A"), log)
        driver.frame(1)
        driver.a.dispatchDetached()
        driver.frame(2)
        assertEquals(listOf("A", "B"), log)
    }

    @Test
    fun `R12b cursor survives twenty moves between roots`() = FrameReplay().use { driver ->
        val input = TextInputWidget(50)
        repeat(20) { i ->
            val index = i % 2
            val root = driver.roots[index]
            val time = i * 1000L
            val initial = driver.frame(time, before = {
                root.addChild("input", input)
                input.isFocused = true
            })
            assertEquals(2, initial[index])
            assertEquals(1, UiFrame.callbackCount, "mount $i")
            assertEquals(2, driver.frame(time + 499)[index])
            assertEquals(1, driver.frame(time + 500)[index])
            assertEquals(2, driver.frame(time + 1000)[index])
        }
        driver.b.removeChild("input")
        assertEquals(0, UiFrame.callbackCount)
        assertEquals(List(40) { it % 2 == 0 }, driver.focus)
    }

    @Test
    fun `cursor registration is cleared on detach and restored on remount`() = FrameReplay().use { driver ->
        val input = TextInputWidget(50)
        driver.a.addChild("input", input)
        input.isFocused = true
        assertEquals(1, UiFrame.callbackCount)

        driver.a.dispatchDetached()
        assertFalse(input.isFocused)
        assertEquals(0, UiFrame.callbackCount)

        driver.a.dispatchAttached()
        input.isFocused = true
        assertEquals(1, UiFrame.callbackCount)
        driver.frame(500)
        assertEquals(1, UiFrame.callbackCount)

        driver.a.dispatchDetached()
        assertEquals(0, UiFrame.callbackCount)
    }

    @Test
    fun `R12c registering during attach leaves no orphan callbacks`() = FrameReplay().use { driver ->
        var calls = 0
        val child = object : AbstractWidget() {
            override fun onAttached() {
                setFrameUpdate { calls++; true }
            }
        }
        repeat(20) {
            driver.a.addChild("child", child)
            driver.frame(it.toLong())
            driver.a.removeChild("child")
            assertEquals(it + 1, calls)
            assertEquals(0, UiFrame.callbackCount)
        }
    }

    @Test
    fun `R12d binding catches up once on reattachment`() = FrameReplay().use { driver ->
        val state = UiState(0)
        val writes = mutableListOf<Int>()
        val child = FillWidget(0)
        child.bindState(state) { writes.add(it); child.setColor(it) }
        driver.a.addChild("row", child)
        state.value = 1
        driver.a.removeChild("row")
        state.value = 7
        state.value = 2
        assertEquals(listOf(0, 1), writes)
        driver.b.addChild("row", child)
        state.value = 3
        assertEquals(listOf(0, 1, 2, 3), writes)
        assertEquals(3, child.color)
    }

    @Test
    fun `R12e removal invalidates the older notification snapshot`() = FrameReplay().use { driver ->
        val state = UiState(0)
        val writes = mutableListOf<Pair<Int, Boolean>>()
        val child = FillWidget(0)
        driver.a.addChild("row", child)
        state.observe({ driver.a.removeChild("row") }, false)
        child.bindState(state) { writes.add(it to isAttached()) }
        state.value = 1
        assertEquals(listOf(0 to true), writes)
    }

    @Test
    fun `R12f nested writes cannot restore stale state`() = FrameReplay().use { driver ->
        val state = UiState(0)
        val writes = mutableListOf<Int>()
        val child = FillWidget(0)
        driver.a.addChild("row", child)
        state.observe({ if (it == 1) state.value = 2 }, false)
        child.bindState(state) { writes.add(it); child.setColor(it) }
        state.value = 1
        assertEquals(listOf(0, 2), writes)
        assertEquals(state.value, child.color)
    }

    @Test
    fun `old snapshot cannot run the new mount or replace its independent business callback`() =
        FrameReplay().use { driver ->
            val input = TextInputWidget(50)
            var count = 0
            val cancel = UiFrame.post {
                if (UiClock.millis() == 500L) {
                    driver.b.addChild("input", input)
                    input.isFocused = true
                    input.setFrameUpdate { count++; true }
                }
            }
            driver.frame(0, before = {
                driver.a.addChild("input", input)
                input.isFocused = true
            })
            input.setFrameUpdate { error("stale registration") }
            assertEquals(listOf(0, 2), driver.frame(500))
            assertEquals(0, count)
            assertEquals(listOf(0, 1), driver.frame(1000))
            assertEquals(1, count)
            cancel()
            input.isFocused = false
            assertEquals(1, UiFrame.callbackCount)
            driver.b.removeChild("input")
            assertEquals(0, UiFrame.callbackCount)
        }

    @Test
    fun `binding only subscribes on mount and writes current color into actual vertices`() =
        FrameReplay().use { driver ->
            val state = UiState(0xff000000.toInt())
            val child = FillWidget(0)
            val log = mutableListOf<Int>()
            val cancel = child.bindState(state) { log.add(it); child.setColor(it) }
            repeat(20) { i ->
                assertEquals(0, state.subscriberCount)
                state.value = -1
                state.value = 0xff000000.toInt() or ((i + 1) shl 16)
                val root = driver.roots[i % 2]
                root.addChild("color", child)
                assertEquals(1, state.subscriberCount)
                driver.frame(i.toLong())
                val bytes = Canvas().also(root::render).quads().single()
                assertEquals(i + 1, bytes[12].toInt())
                root.removeChild("color")
            }
            assertEquals(21, log.size)
            cancel()
            driver.b.addChild("color", child)
            assertEquals(0, state.subscriberCount)
        }
}
