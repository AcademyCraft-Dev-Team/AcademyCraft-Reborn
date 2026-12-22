package org.academy.internal.client.app.music.ui

import com.mojang.blaze3d.platform.InputConstants
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.widget.TextWidget
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MusicControlsTest {
    @Test
    fun leftClickOverContentCommitsOnlyOnceOnRelease() {
        var clicks = 0
        val button = MusicControls {}.button { clicks++ }
        button.addChild("title", TextWidget("Play"))
        button.layout(0f, 0f, 24f, 20f)
        val press = MouseEvent.createPressEvent(12.0, 10.0, InputConstants.MOUSE_BUTTON_LEFT)
        button.dispatchEvent(press)
        assertTrue(press.isConsumed)
        assertEquals(0, clicks)
        repeat(2) {
            button.dispatchEvent(MouseEvent.createReleaseEvent(12.0, 10.0, InputConstants.MOUSE_BUTTON_LEFT))
        }
        assertEquals(1, clicks)
    }

    @Test
    fun otherButtonsAndOutsideReleaseDoNotCommit() {
        var clicks = 0
        val button = MusicControls {}.button { clicks++ }
        button.layout(0f, 0f, 24f, 20f)
        for (key in listOf(InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.MOUSE_BUTTON_MIDDLE)) {
            val press = MouseEvent.createPressEvent(12.0, 10.0, key)
            button.dispatchEvent(press)
            assertFalse(press.isConsumed)
            button.dispatchEvent(MouseEvent.createReleaseEvent(12.0, 10.0, key))
        }
        button.dispatchEvent(MouseEvent.createPressEvent(12.0, 10.0, InputConstants.MOUSE_BUTTON_LEFT))
        button.dispatchEvent(MouseEvent.createReleaseEvent(30.0, 10.0, InputConstants.MOUSE_BUTTON_LEFT))
        assertEquals(0, clicks)
    }
}
