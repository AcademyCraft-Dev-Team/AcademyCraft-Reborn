package org.academy.internal.client.gui.screen

import org.academy.internal.client.gui.chrome.SkillGuiTokens
import org.academy.internal.client.gui.chrome.TerminalFrameWidget
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.widget.ButtonWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.ScrollPanelWidget
import org.academy.api.client.gui.widget.WidgetContainer

internal fun WidgetContainer.darkmatterPanel(
    name: String,
    width: Int,
    height: Int,
    build: FrameLayoutWidget.() -> Unit
) = frame(name) {
    lp(width.toFloat(), height.toFloat(), Gravity.CENTER)

    add("background", TerminalFrameWidget())
    build()
}

internal fun ButtonWidget.caption(value: String) = text(value, "label") {
    lp(gravity = Gravity.CENTER)
    textSize = SkillGuiTokens.FONT_BODY
    gravity = Gravity.CENTER
}

internal fun WidgetContainer.darkmatterScrollBar(
    name: String,
    panel: ScrollPanelWidget,
    x: Int,
    y: Int,
    height: Int
) = scrollBar(panel, name = name) {
    lp { at(x, y, 4, height) }

    setShowBackground(true)
    setTrackColor(SkillGuiTokens.SCROLL_TRACK)
    setThumbColor(SkillGuiTokens.SCROLL_THUMB)
}
