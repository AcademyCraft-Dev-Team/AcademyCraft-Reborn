package org.academy.api.client.gui.frame

import com.google.gson.Gson
import org.academy.api.client.app.App
import org.academy.api.client.gui.render.layoutIfDirty
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.gui.widget.WidgetContext
import org.academy.api.client.hud.terminal.AppOpening
import org.academy.api.client.hud.terminal.TerminalConfig
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.resources.R
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TerminalOpeningTest {
    private class TestApp(override val transition: App.Transition) : App {
        override fun createContext() = object : WidgetContext {
            private val page = FrameLayoutWidget()
            override fun get() = page
        }

        override fun name() = "test"
        override fun icon() = R.textures.gui.terminal.icon
    }

    @Test
    fun `all five openings settle without reversing or stretching the page`() = FrameReplay().use {
        val signatures = mutableSetOf<List<Float>>()
        for (transition in App.Transition.entries) {
            for (opening in AppOpening.entries) {
                val config = TerminalConfig().apply { appOpening = opening }
                val terminal = TerminalHud.Context(config)
                val host = terminal.get()
                val panel = host.children.getValue("main") as WidgetContainer
                val menu = panel.children.getValue("content")
                val apps = panel.children.getValue("app_container")
                try {
                    terminal.openApp(TestApp(transition))
                    var width = 150f
                    var left = 458f
                    var opacity = 0f
                    var x = apps.translationX
                    var y = apps.translationY
                    var reveal = apps.revealY
                    for (ms in 0L..opening.durationMillis + 10L step 5) {
                        UiClock.at(ms * 1_000_000L) { UiFrame.onFrame() }
                        host.layoutIfDirty(640f, 360f)
                        val nextWidth = panel.width * panel.revealX
                        val nextLeft = panel.x + panel.translationX + (panel.width - nextWidth) / 2f
                        assertTrue(nextWidth in width..384f && nextLeft in 128f..left)
                        assertEquals(1f, panel.scaleX)
                        assertEquals(384f, apps.width)
                        assertTrue(apps.alpha in opacity..1f && apps.isEnabled == (apps.alpha > 0f))
                        assertTrue(apps.translationX in 0f..x && apps.translationY in 0f..y && apps.revealY in reveal..1f)
                        if (transition == App.Transition.FADE_THROUGH) assertEquals(0f, menu.alpha * apps.alpha)
                        width = nextWidth
                        left = nextLeft
                        opacity = apps.alpha
                        x = apps.translationX
                        y = apps.translationY
                        reveal = apps.revealY
                        if (ms == 50L && transition == App.Transition.CROSSFADE) {
                            assertTrue(width > 250f && opacity > 0f)
                            signatures.add(listOf(width, x, y, reveal))
                        }
                        if (ms >= opening.durationMillis) {
                            assertEquals(384f, width)
                            assertEquals(128f, left)
                            assertEquals(1f, opacity)
                            assertEquals(0f, x)
                            assertEquals(0f, y)
                            assertEquals(1f, reveal)
                            assertFalse(menu.isVisible())
                        }
                    }
                } finally {
                    host.dispatchDetached()
                }
            }
        }
        assertEquals(5, signatures.size)
    }

    @Test
    fun `rapid previews reuse the page and cancel all prior motion`() = FrameReplay().use {
        val config = TerminalConfig()
        val terminal = TerminalHud.Context(config)
        val host = terminal.get()
        val panel = host.children.getValue("main") as WidgetContainer
        val apps = panel.children.getValue("app_container") as WidgetContainer
        fun frame(ms: Long) {
            UiClock.at(ms * 1_000_000L) { UiFrame.onFrame() }
            host.layoutIfDirty(640f, 360f)
        }
        try {
            terminal.openApp(TestApp(App.Transition.CROSSFADE))
            val page = apps.children.getValue("current_app")
            frame(0)
            frame(40)
            var now = 40L
            for (style in AppOpening.entries + AppOpening.CURTAIN + AppOpening.QUICK) {
                config.appOpening = style
                terminal.replayOpening()
                frame(now)
                assertSame(page, apps.children.getValue("current_app"))
                assertEquals(0f, terminal.viewStateProgress)
                assertEquals(0f, apps.alpha)
                now += 45L
                frame(now)
                assertTrue((apps.translationX > 0f) == (style == AppOpening.SLIDE))
                assertTrue((apps.translationY > 0f) == (style == AppOpening.RISE))
                assertTrue((apps.revealY < 1f) == (style == AppOpening.CURTAIN))
            }
            terminal.closeApp()
            frame(now)
            frame(now + 500L)
            assertEquals(0f, terminal.viewStateProgress)
            assertFalse(apps.isVisible())
            assertTrue(panel.children.getValue("content").isEnabled)
        } finally {
            host.dispatchDetached()
        }
    }

    @Test
    fun `saved styles survive reload and missing or unknown styles use quick`() {
        val gson = Gson()
        fun read(json: String) = gson.fromJson(json, TerminalConfig::class.java)
        for (json in listOf("{}", """{"appOpening":"UNKNOWN"}""", """{"appOpening":null}""")) {
            assertEquals(AppOpening.QUICK, read(json).appOpening)
        }
        for (opening in AppOpening.entries) {
            val config = read("""{"blurRadius":8}""").apply { appOpening = opening }
            val loaded = read(gson.toJson(config))
            assertEquals(opening, loaded.appOpening)
            assertEquals(8f, loaded.blurRadius)
        }
    }
}
