package org.academy.internal.client.app.tutorial

import org.academy.api.client.gui.event.ScrollEvent
import com.google.gson.JsonParser
import net.minecraft.locale.Language
import net.minecraft.network.chat.FormattedText
import org.academy.api.client.app.App
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiClock
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.layoutIfDirty
import org.academy.api.client.gui.widget.ScrollPanelWidget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.resources.R
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TutorialLayoutTest {
    private fun expectedLeft(width: Float, progress: Float): Float {
        val rightAligned = width - 32f - 150f
        val centered = (width - 384f) / 2f
        return rightAligned + progress * (centered - rightAligned)
    }

    @Test
    fun `guide closes in sequence and the next app still crossfades`() = FrameReplay().use {
        val terminal = TerminalHud.Context()
        val host = terminal.get()
        val panel = host.children.getValue("main") as WidgetContainer
        val menu = panel.children.getValue("content")
        val apps = panel.children.getValue("app_container")
        fun sample(ms: Long) {
            UiClock.at(ms * 1_000_000) { UiFrame.onFrame() }
            host.layoutIfDirty(640f, 360f)
        }
        try {
            sample(0)
            terminal.openApp(TutorialApp)
            for (ms in 0L..120L step 20) sample(ms)
            assertEquals(1f, terminal.viewStateProgress)
            terminal.closeApp()
            sample(120)
            sample(195)
            assertFalse(apps.isVisible())
            assertEquals(0f, menu.alpha)
            sample(270)
            assertEquals(1f, menu.alpha)
            sample(320)
            assertEquals(0.125f, terminal.viewStateProgress)
            assertEquals(
                expectedLeft(640f, 0.125f),
                panel.x + panel.translationX + (panel.width - panel.width * panel.revealX) / 2f
            )
            sample(520)
            terminal.openApp(object : App {
                override fun createContext() = TutorialApp.createContext()
                override fun name() = "other"
                override fun icon() = TutorialApp.icon()
            })
            fun sampleApp(ms: Long) = sample(520L + ms)
            sampleApp(0)
            assertFalse(apps.isEnabled)
            sampleApp(30)
            assertEquals(0.578125f, terminal.viewStateProgress)
            assertEquals(0.25f, menu.alpha)
            assertTrue(apps.alpha in 0.20f..0.21f && apps.isEnabled)
            sampleApp(60)
            assertFalse(menu.isVisible())
            assertEquals(0.875f, terminal.viewStateProgress)
            assertEquals(154.625f, panel.translationX + panel.x)
            sampleApp(100)
            assertEquals(1f, apps.alpha)
            sampleApp(120)
            assertEquals(1f, panel.scaleX)
            assertEquals(1f, terminal.viewStateProgress)
            assertEquals(0f, panel.translationX)
        } finally {
            host.dispatchDetached()
        }
    }

    @Test
    fun `a long frame cannot skip the guide reveal or separate it from the fades`() = FrameReplay().use {
        val terminal = TerminalHud.Context()
        val host = terminal.get()
        val panel = host.children.getValue("main") as WidgetContainer
        val menu = panel.children.getValue("content")
        val apps = panel.children.getValue("app_container")
        fun sample(ms: Long) {
            UiClock.at(ms * 1_000_000) { UiFrame.onFrame() }
            host.layoutIfDirty(640f, 360f)
        }
        try {
            terminal.openApp(TutorialApp)
            sample(0)
            sample(500)
            assertEquals(0.875f, terminal.viewStateProgress)
            assertFalse(menu.isVisible())
            assertTrue(apps.alpha in 0.14f..0.15f)
            sample(520)
            assertEquals(0.962963f, terminal.viewStateProgress, 0.0001f)
            assertEquals(0.5f, apps.alpha, 0.0001f)
            sample(780)
            assertEquals(1f, apps.alpha)
            assertEquals(1f, terminal.viewStateProgress)
            assertEquals(384f, panel.width * panel.revealX * panel.scaleX)
        } finally {
            host.dispatchDetached()
        }
    }

    @Test
    fun `terminal reveal lays out the translated guide once at its final width`() = FrameReplay().use {
        val original = Language.getInstance()
        val translations = checkNotNull(javaClass.getResourceAsStream("/assets/academy/lang/zh_cn.json"))
            .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
        Language.inject(object : Language() {
            override fun getOrDefault(elementId: String, defaultValue: String) =
                translations.get(elementId)?.asString ?: defaultValue

            override fun has(elementId: String) = translations.has(elementId)
            override fun isDefaultRightToLeft() = false
            override fun getVisualOrder(logicalOrderText: FormattedText) = original.getVisualOrder(logicalOrderText)
        })
        val terminal = TerminalHud.Context()
        val host = terminal.get()
        try {
            host.layoutIfDirty(640f, 360f)
            terminal.openApp(TutorialApp)
            val panel = host.children.getValue("main") as WidgetContainer
            val menu = panel.children.getValue("content")
            val apps = panel.children.getValue("app_container") as WidgetContainer
            val page = apps.children.getValue("current_app")
            val window = UiSampleWindow(0, 34)
            val root = UiSampleWindow.Root("terminal", "tutorial", 1, 1, 1)
            var previous = 0f
            for (frame in 0L..33L) {
                val ms = frame * 10
                UiClock.at(ms * 1_000_000) { UiFrame.onGameFrame() }
                window.record(frame, root) {
                    measure(UiSampleWindow.Stage.LAYOUT) { host.layoutIfDirty(640f, 360f) }
                }
                val progress = terminal.viewStateProgress
                assertTrue(progress in previous..1f)
                assertEquals(1f, panel.scaleX)
                previous = progress
                val visibleWidth = panel.width * panel.revealX * panel.scaleX
                val left = panel.x + panel.translationX + (panel.width - visibleWidth) / 2f
                assertEquals(150f + 234f * progress, visibleWidth, 0.02f)
                assertEquals(expectedLeft(640f, progress), left, 0.02f)
                assertFalse(panel.isMouseOver(left - 0.1, 180.0))
                assertTrue(panel.isMouseOver(left + 0.1, 180.0))
                assertTrue(panel.isMouseOver(left + visibleWidth - 0.1, 180.0))
                assertFalse(panel.isMouseOver(left + visibleWidth + 0.1, 180.0))
                when (ms) {
                    0L -> assertEquals(0f, progress)
                    20L -> assertEquals(0.25f, menu.alpha, 0.0001f)
                    40L -> {
                        assertFalse(menu.isVisible())
                        assertEquals(0f, apps.alpha)
                        assertEquals(0.703704f, progress, 0.0001f)
                    }

                    80L -> assertEquals(0.5f, apps.alpha, 0.0001f)
                    120L -> assertEquals(1f, apps.alpha)
                }
                if (ms >= 120L) assertEquals(1f, progress)
                assertEquals(R.ui.terminal_hud.unfolded_main_width, page.width)
                assertEquals(0f, page.x)
            }
            val samples = window.samples()
            val first = samples.first()
            val layout = first.details.getValue(UiSampleWindow.Stage.LAYOUT)
            assertTrue(UiSampleWindow.Detail.WRAP in layout)
            assertTrue(layout.values.sum() <= first.nanos.getValue(UiSampleWindow.Stage.LAYOUT))
            assertTrue(first.counters.getValue("shapeHits") in 1..first.counters.getValue("shapeRequests"))
            val wraps = samples.map { it.counters.getOrDefault("textWraps", 0L) }
            assertTrue(wraps.first() > 0)
            assertEquals(0L, wraps.drop(1).sum(), wraps.toString())
            for (counter in listOf("widgetMeasures", "containerLayouts")) {
                assertEquals(listOf(0L, 4L), samples.filter { counter in it.counters }.map { it.frameId })
            }
            val body = (page as WidgetContainer).children.getValue("body") as WidgetContainer
            val article = body.children.getValue("article") as WidgetContainer
            val route = article.children.getValue("page") as WidgetContainer
            val scroll = route.children.getValue("scroll") as ScrollPanelWidget
            val content = checkNotNull(scroll.content)
            assertTrue(scroll.maxScroll > 0f, "article ${content.height} viewport ${scroll.height}")
            assertEquals(scroll.getAbsoluteY() + 5f, content.getAbsoluteY())
            val callbacks = UiFrame.callbackCount
            val wheel = ScrollEvent(
                scroll.getAbsoluteX() + 12.0, scroll.getAbsoluteY() + 12.0, -100.0
            )
            host.dispatchEvent(wheel)
            assertTrue(wheel.isConsumed)
            assertEquals(callbacks + 1, UiFrame.callbackCount)
            UiClock.at(2_400_000_000L) { UiFrame.onGameFrame() }
            assertEquals(scroll.maxScroll, scroll.scrollY)
            assertEquals(scroll.getAbsoluteY() + scroll.height - 5f, content.getAbsoluteY() + content.height, 0.001f)
            assertEquals(callbacks, UiFrame.callbackCount)
            assertFalse(host.isLayoutDirty)
        } finally {
            host.dispatchDetached()
            Language.inject(original)
        }
    }

    @Test
    fun `guide outside the terminal follows real layout constraints`() = FrameReplay().use { driver ->
        val page = TutorialApp.createContext().get()
        driver.a.addChild("guide", page)
        for (width in listOf(240f, 410f)) {
            driver.a.requestLayout()
            driver.a.layoutIfDirty(width, 200f)
            assertEquals(width, page.width)
        }
    }

    @Test
    fun `terminal tracks resize and reverses from the current visible bounds`() = FrameReplay().use {
        val terminal = TerminalHud.Context()
        val host = terminal.get()
        val panel = host.children.getValue("main") as WidgetContainer
        val content = panel.children.getValue("content")
        fun rightMargin() = host.width - content.getAbsoluteX() - content.getAbsoluteTranslationX() - content.width

        fun sample(ms: Long, width: Float, expectedProgress: Float) {
            UiClock.at(ms * 1_000_000) { UiFrame.onFrame() }
            if (host.width != width) host.requestLayout()
            host.layoutIfDirty(width, 360f)
            val visible = 150f + 234f * expectedProgress
            val left = expectedLeft(width, expectedProgress)
            assertEquals(expectedProgress, terminal.viewStateProgress, 0.000001f)
            assertEquals(visible, panel.width * panel.revealX * panel.scaleX, 0.001f)
            assertEquals(left, panel.x + panel.translationX + (panel.width - visible) / 2f, 0.0001f)
            assertFalse(panel.isMouseOver(left - 0.1, 180.0))
            assertTrue(panel.isMouseOver(left + 0.1, 180.0))
            assertFalse(panel.isMouseOver(left + visible + 0.1, 180.0))
        }
        try {
            sample(0, 640f, 0f)
            assertEquals(150f, content.width)
            assertEquals(32f, rightMargin())
            terminal.openApp(TutorialApp)
            sample(0, 640f, 0f)
            val progress = 0.875f
            sample(30, 640f, 0.578125f)
            sample(60, 640f, progress)
            sample(60, 800f, progress)
            terminal.closeApp()
            sample(60, 800f, progress)
            sample(235, 800f, progress / 8f)
            sample(410, 800f, 0f)
            assertTrue(content.isVisible() && content.isEnabled)
            assertEquals(32f, rightMargin())
        } finally {
            host.dispatchDetached()
        }
    }
}
