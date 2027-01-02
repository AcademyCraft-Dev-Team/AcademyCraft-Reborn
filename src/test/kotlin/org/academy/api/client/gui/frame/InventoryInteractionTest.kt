package org.academy.api.client.gui.frame

import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.frame
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.row
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.layoutIfDirty
import org.academy.api.client.gui.screen.InventoryGeometry
import org.academy.api.client.gui.screen.InventoryGestures
import org.academy.api.client.gui.screen.revealInventory
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.joml.Vector3f
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class InventoryInteractionTest {
    @Test
    fun `inventory uses one reveal clock for the clip board and slots without resizing children`() =
        FrameReplay().use { driver ->
            lateinit var page: FrameLayoutWidget
            val row = driver.a.row {
                lp { size(176f, 187f) }

                page = frame {
                    lp { matchParent() }

                    fill(-1)
                }

                revealInventory(page, 600)
            }
            driver.a.layoutIfDirty(320f, 240f)
            assertTrue(Canvas().also(driver.a::render).commands.isEmpty())
            assertFalse(page.isMouseOver(16.0, 0.0))
            for ((ms, scale) in listOf(0L to 0f, 60L to 0.5f, 600L to 1f)) {
                UiClock.at(ms * 1_000_000) { UiFrame.onGameFrame() }
                assertFalse(driver.a.isLayoutDirty)
                assertEquals(187f, page.height)
                assertEquals(scale, row.revealY)
                assertEquals(scale, page.scaleY)
                if (scale == 0f) continue
                val command = Canvas().also(driver.a::render).commands.single()
                val board = InventoryGeometry(page.height * page.scaleY, page.translationY)
                assertEquals(board.height, command.scissorRect!!.height)
                val center = command.pose.pose().transformPosition(16f, 114f, 0f, Vector3f())
                assertEquals(board.project(92f) + 22f, center.y)
                assertTrue(page.isMouseOver(16.0, board.height - 1.0))
                assertFalse(page.isMouseOver(16.0, board.height.toDouble()))
                page.cancelAnimations()
            }
        }

    @Test
    fun `slot centers stay on the board and the pointer maps back to slot two`() {
        val cases = listOf(187f to 0f, 93.5f to 0f, 187f to 20f, 93.5f to 20f)
        val expected = listOf(92f, 35f, 112f, 55f)
        val rows = mapOf(2 to 84, 11 to 102, 20 to 120)
        cases.forEachIndexed { i, (height, dy) ->
            val board = InventoryGeometry(height, dy)
            assertEquals(expected[i], board.project(92f))
            val y = board.unproject(expected[i].toDouble())!!
            assertEquals(2, rows.entries.single { y >= it.value - 1 && y < it.value + 17 }.key)
            assertTrue(board.contains(52.0, board.project(-3f).toDouble(), 176))
        }
        assertNull(InventoryGeometry(0f, 0f).unproject(0.0))
    }

    @Test
    fun `changing pages during press cannot start or release a menu drag`() {
        val input = InventoryGestures()
        val log = mutableListOf<Int>()
        fun drag(release: Boolean) {
            if (input.owner(0, release) == InventoryGestures.Owner.MENU) log.add(if (release) 4 else 3)
        }
        input.press(0, false, { input.cancel(); true }, { log.add(-999) })
        drag(false)
        drag(true)
        assertTrue(log.isEmpty())
        input.press(0, true, { false }, { log.add(2) })
        drag(false)
        drag(true)
        drag(true)
        assertEquals(listOf(2, 3, 4), log)
        input.press(0, true, { false }, { log.add(2) })
        input.cancel()
        drag(true)
        assertEquals(listOf(2, 3, 4, 2), log)
    }
}
