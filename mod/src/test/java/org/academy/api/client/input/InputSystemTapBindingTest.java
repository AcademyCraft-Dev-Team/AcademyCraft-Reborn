package org.academy.api.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.academy.api.client.input.InputSystem.InputType.KEYBOARD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InputSystemTapBindingTest {
    private static final String TOGGLE = "test_terminal_toggle";
    private static final String SKILL = "test_alt_skill";
    private static final int ALT = GLFW.GLFW_MOD_ALT;
    private static final int RIGHT_ALT = InputSystem.pinModifierSides(ALT, InputSystem.SIDE_RIGHT);
    private final List<InputSystem.BindingContext> taps = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        InputSystem.cancelRebind();
        InputSystem.removeKeyBinding(TOGGLE);
        InputSystem.removeKeyBinding(SKILL);
        InputSystem.clearModifierSnapshotsForTesting();
    }

    @Test
    void interleavedKeysAndRepeatsPreserveOnlyTheOriginalRelease() {
        register();
        pressAlt();
        key(InputConstants.KEY_RALT, InputConstants.REPEAT, ALT);
        key(InputConstants.KEY_LALT, InputConstants.PRESS, ALT);
        key(InputConstants.KEY_LALT, InputConstants.RELEASE, RIGHT_ALT);
        key(InputConstants.KEY_F10, InputConstants.PRESS, RIGHT_ALT);
        key(InputConstants.KEY_F10, InputConstants.RELEASE, RIGHT_ALT);
        assertTrue(taps.isEmpty());

        releaseAlt();
        releaseAlt();
        assertEquals(List.of(new InputSystem.BindingContext(
                KEYBOARD, InputConstants.KEY_RALT, InputConstants.RELEASE, RIGHT_ALT)), taps);
    }

    @Test
    void savedReleaseBindingStillRequiresItsOwnPress() {
        InputSystem.addTapKeyBinding(TOGGLE, InputSystem.combo(KEYBOARD, InputConstants.KEY_RALT,
                InputConstants.RELEASE, InputSystem.ANY_MODIFIER, true), taps::add);
        releaseAlt();
        assertTrue(taps.isEmpty());
        pressAlt();
        releaseAlt();
        assertEquals(1, taps.size());
    }

    @Test
    void usingAnAltShortcutDoesNotAlsoOpenTheTerminal() {
        register();
        var uses = new AtomicInteger();
        InputSystem.addKeyBinding(SKILL, InputSystem.combo(KEYBOARD, InputConstants.KEY_R,
                InputConstants.PRESS, ALT, true), ignored -> uses.incrementAndGet());
        pressAlt();
        key(InputConstants.KEY_R, InputConstants.PRESS, RIGHT_ALT);
        key(InputConstants.KEY_R, InputConstants.RELEASE, RIGHT_ALT);
        releaseAlt();
        assertEquals(1, uses.get());
        assertTrue(taps.isEmpty());
    }

    @Test
    void inputAndBindingChangesDiscardTheOldPress() {
        register();
        pressAlt();
        InputSystem.cancelPendingTaps();
        releaseAlt();
        pressAlt();
        InputSystem.setKeyBindingEnabled(TOGGLE, false);
        InputSystem.setKeyBindingEnabled(TOGGLE, true);
        releaseAlt();
        pressAlt();
        InputSystem.beginRebind(TOGGLE, () -> {});
        InputSystem.cancelRebind();
        releaseAlt();
        pressAlt();
        InputSystem.updateKeyBinding(TOGGLE, InputSystem.combo(KEYBOARD, InputConstants.KEY_R,
                InputConstants.PRESS, ALT, true));
        releaseAlt();
        assertTrue(taps.isEmpty());

        key(InputConstants.KEY_R, InputConstants.PRESS, RIGHT_ALT);
        key(InputConstants.KEY_R, InputConstants.RELEASE, 0);
        assertEquals(1, taps.size());
    }

    private void register() {
        InputSystem.addTapKeyBinding(TOGGLE, InputSystem.combo(KEYBOARD, InputConstants.KEY_RALT,
                InputConstants.PRESS, InputSystem.ANY_MODIFIER, true), taps::add);
    }

    private static void pressAlt() {
        key(InputConstants.KEY_RALT, InputConstants.PRESS, RIGHT_ALT);
    }

    private static void releaseAlt() {
        key(InputConstants.KEY_RALT, InputConstants.RELEASE, 0);
    }

    private static void key(int input, int action, int modifiers) {
        try (var ignored = InputSystem.beginTimeIndependentInput(KEYBOARD, input, action, modifiers, false)) {
            InputSystem.dispatch(KEYBOARD, input, action, InputSystem.modifiersForDispatch(KEYBOARD, input, action, modifiers));
        }
    }
}
