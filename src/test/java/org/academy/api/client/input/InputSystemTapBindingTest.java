package org.academy.api.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.academy.api.client.input.InputSystem.InputType.KEYBOARD;
import static org.academy.api.client.input.InputSystem.InputType.MOUSE;
import static org.junit.jupiter.api.Assertions.assertEquals;

class InputSystemTapBindingTest {
    private static final String BINDING = "test_tap";
    private final List<InputSystem.BindingContext> taps = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        InputSystem.removeKeyBinding(BINDING);
        InputSystem.resetInputState();
    }

    @Test
    void completesOnlyOnTheTriggeringReleaseAndUsesPressModifiers() {
        register();
        dispatch(KEYBOARD, InputConstants.KEY_RALT, InputConstants.PRESS, InputConstants.MOD_ALT);
        dispatch(KEYBOARD, InputConstants.KEY_RALT, InputConstants.REPEAT, InputConstants.MOD_ALT);
        dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, InputConstants.MOD_ALT);
        dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.RELEASE, InputConstants.MOD_ALT);
        dispatch(MOUSE, InputConstants.MOUSE_BUTTON_LEFT, InputConstants.PRESS, 0);
        dispatch(MOUSE, InputConstants.MOUSE_BUTTON_LEFT, InputConstants.RELEASE, 0);
        assertEquals(List.of(), taps);

        dispatch(KEYBOARD, InputConstants.KEY_RALT, InputConstants.RELEASE, 0);
        dispatch(KEYBOARD, InputConstants.KEY_RALT, InputConstants.RELEASE, 0);
        assertEquals(List.of(new InputSystem.BindingContext(
                KEYBOARD, InputConstants.KEY_RALT, InputConstants.RELEASE, InputConstants.MOD_ALT)), taps);
    }

    @Test
    void cancelsPendingTapsWhenBindingsOrInputContextChange() {
        register();
        press();
        InputSystem.setKeyBindingEnabled(BINDING, false);
        InputSystem.setKeyBindingEnabled(BINDING, true);
        release();
        press();
        InputSystem.beginRebind(BINDING, () -> {});
        InputSystem.cancelRebind();
        release();
        press();
        InputSystem.resetInputState();
        release();
        assertEquals(List.of(), taps);

        press();
        release();
        assertEquals(1, taps.size());
    }

    private void register() {
        InputSystem.addTapKeyBinding(BINDING, InputSystem.combo(KEYBOARD, InputConstants.KEY_RALT,
                InputConstants.PRESS, InputSystem.ANY_MODIFIER, true), taps::add);
    }

    private void press() {
        dispatch(KEYBOARD, InputConstants.KEY_RALT, InputConstants.PRESS, InputConstants.MOD_ALT);
    }

    private void release() {
        dispatch(KEYBOARD, InputConstants.KEY_RALT, InputConstants.RELEASE, 0);
    }

    private static void dispatch(InputSystem.InputType type, int key, int action, int modifiers) {
        try (var scope = InputSystem.beginTimeIndependentInput(type, key, action, modifiers, false)) {
            InputSystem.dispatch(type, key, action, InputSystem.modifiersForDispatch(type, key, action, modifiers));
        }
    }
}
