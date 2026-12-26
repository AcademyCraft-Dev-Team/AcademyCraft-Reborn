package org.academy.api.client.gui.widget

import com.mojang.blaze3d.platform.InputConstants
import org.academy.api.client.gui.event.MouseEvent
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class ButtonWidgetHitTest {
    @Test
    fun staleHoverStateDoesNotAcceptPressOutsideCurrentBounds() {
        val button = ButtonWidget()
        button.layout(10f, 10f, 26f, 26f)
        button.isHovered = true

        val event = MouseEvent.createPressEvent(100.0, 100.0, InputConstants.MOUSE_BUTTON_LEFT)
        button.dispatchEvent(event)

        assertFalse(event.isConsumed)
        assertFalse(button.isPressed)
    }

    @Test
    fun staleHoverDoesNotToggleOutsideCurrentBounds() {
        val toggle = ToggleButtonWidget()
        toggle.layout(10f, 10f, 26f, 26f)
        toggle.isHovered = true

        val event = MouseEvent.createPressEvent(100.0, 100.0, InputConstants.MOUSE_BUTTON_LEFT)
        toggle.dispatchEvent(event)

        assertFalse(event.isConsumed)
        assertFalse(toggle.isChecked)
    }
}
