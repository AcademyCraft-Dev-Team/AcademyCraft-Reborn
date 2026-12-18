package org.academy.internal.client.gui.screen

import com.mojang.blaze3d.platform.InputConstants
import org.academy.api.client.gui.event.MouseEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OutputControlInputTest {
    @Test
    fun leftButtonDragsUntilReleaseAndOnlyRightButtonResets() {
        var resets = 0
        val slider = OutputControlScreen.OutputSeekBar { resets++ }
        slider.layout(0f, 0f, 100f, 10f)

        val left = InputConstants.MOUSE_BUTTON_LEFT
        slider.dispatchEvent(MouseEvent.createPressEvent(25.0, 5.0, left))
        assertEquals(25f, slider.progress)
        slider.dispatchEvent(MouseEvent.createDragEvent(75.0, 5.0, left, 50.0, 0.0))
        assertEquals(75f, slider.progress)
        slider.dispatchEvent(MouseEvent.createReleaseEvent(75.0, 5.0, left))
        slider.dispatchEvent(MouseEvent.createDragEvent(85.0, 5.0, left, 10.0, 0.0))
        assertEquals(75f, slider.progress)

        slider.dispatchEvent(MouseEvent.createPressEvent(50.0, 5.0, InputConstants.MOUSE_BUTTON_MIDDLE))
        assertEquals(75f, slider.progress)
        assertEquals(0, resets)
        slider.dispatchEvent(MouseEvent.createPressEvent(50.0, 5.0, InputConstants.MOUSE_BUTTON_RIGHT))
        assertEquals(1, resets)
    }
}
