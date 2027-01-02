package org.academy.api.client.gui.frame

import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.internal.client.gui.screen.AbilityDeveloperScreen.Cover
import org.academy.internal.client.gui.screen.AbilityDeveloperScreen.CoverHost
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CoverReplayTest {
    @Test
    fun `closing starts at interruption and settles both properties before one removal`() =
        FrameReplay().use { driver ->
            val main = FrameLayoutWidget()
            driver.a.addChild("main", main)
            var rebuilds = 0
            val host = CoverHost(driver.a, main) { rebuilds++ }
            val cover = Cover { host.dismiss() }
            val removals = mutableListOf<Pair<Float, Float>>()
            cover.addOnDetach { removals.add(cover.alpha to cover.blur.blurRadius) }

            fun checkCover(alpha: Float, radius: Float) {
                assertEquals(alpha, cover.alpha)
                assertEquals(radius, cover.blur.blurRadius)
                repeat(2) {
                    val canvas = Canvas().apply { drawWidget(driver.a) }
                    assertEquals(if (radius > 0f) listOf(radius) else emptyList(), canvas.blurRegions.map { it.radius })
                }
            }

            driver.frame(0, before = { host.show(cover) })
            checkCover(0f, 0f)
            assertFalse(main.isEnabled)
            driver.frame(150, after = {
                checkCover(0.875f, 7f)
                assertTrue(host.dismiss())
                assertFalse(cover.isEnabled)
                checkCover(0.875f, 7f)
            })
            driver.frame(225, after = {
                assertFalse(host.dismiss(rebuild = true))
                assertFalse(host.dismiss())
            })
            checkCover(0.4375f, 3.5f)
            assertSame(cover, driver.a.children["cover"])
            assertFalse(main.isEnabled)
            assertEquals(0, rebuilds)
            driver.frame(300)
            checkCover(0f, 0f)
            assertNull(host.activeCover)
            assertTrue(main.isEnabled)
            assertEquals(0, UiFrame.callbackCount)
            val next = Cover {}
            driver.frame(301, before = { host.show(next) })
            driver.frame(601)
            assertSame(next, driver.a.children["cover"])
            assertEquals(1f, next.alpha)
            assertEquals(8f, next.blur.blurRadius)
            assertEquals(0, UiFrame.callbackCount)
            assertEquals(listOf(0f to 0f), removals)
            assertEquals(1, rebuilds)
            driver.frame(602, after = { assertTrue(host.dismiss()) })
            driver.frame(677)
            assertEquals(0.5f, next.alpha)
            assertEquals(4f, next.blur.blurRadius)
            assertFalse(main.isEnabled)
            driver.frame(752)
            assertEquals(0f, next.alpha)
            assertEquals(0f, next.blur.blurRadius)
            assertNull(host.activeCover)
            assertTrue(main.isEnabled)
            assertEquals(1, rebuilds)
            assertEquals(0, UiFrame.callbackCount)
        }

    @Test
    fun `zero radius receives clicks and replacement cancels pending removal`() = FrameReplay().use { driver ->
        val main = FrameLayoutWidget()
        driver.a.addChild("main", main)
        val host = CoverHost(driver.a, main) { error("stale rebuild") }
        val cover = Cover { host.dismiss(rebuild = true) }
        driver.frame(0, before = { host.show(cover) }, after = {
            val click = MouseEvent.createPressEvent(5.0, 5.0, 0)
            driver.a.dispatchEvent(click)
            assertTrue(click.isConsumed)
            assertFalse(cover.isEnabled)
        })
        val replacement = Cover {}
        driver.a.replaceChild("cover", replacement)
        driver.frame(300)
        assertSame(replacement, driver.a.children["cover"])
        assertNull(host.activeCover)
        assertEquals(0, UiFrame.callbackCount)
    }
}
