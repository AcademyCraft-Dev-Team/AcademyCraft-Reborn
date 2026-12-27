package org.academy.api.client.gui.screen

import net.minecraft.Util
import org.academy.api.client.gui.event.MouseButtonEvent
import org.academy.api.client.input.CharacterEvent
import kotlin.math.abs

internal class ScreenInput {
    private var lastClick: MouseButtonEvent? = null
    private var lastClickTime = 0L
    private var highSurrogate: Char? = null

    fun isDoubleClick(click: MouseButtonEvent): Boolean {
        val previous = lastClick
        val now = Util.getMillis()
        lastClick = click
        val elapsed = now - lastClickTime
        lastClickTime = now
        return previous != null && elapsed < 250L && click.button() == previous.button()
                && abs(click.x() - previous.x()) <= 4 && abs(click.y() - previous.y()) <= 4
    }

    fun charTyped(char: Char, modifiers: Int, handler: (CharacterEvent) -> Boolean): Boolean {
        val high = highSurrogate
        highSurrogate = char.takeIf { it.isHighSurrogate() }
        if (highSurrogate != null) return true
        val codepoint = when {
            !char.isLowSurrogate() -> char.code
            high != null -> Character.toCodePoint(high, char)
            else -> return false
        }
        return handler(CharacterEvent(codepoint, modifiers))
    }
}
