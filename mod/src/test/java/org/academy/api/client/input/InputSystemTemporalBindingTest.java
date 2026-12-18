package org.academy.api.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class InputSystemTemporalBindingTest {
    private static final String ESCAPE = "temporal_test_escape";
    private static final String ORDINARY = "temporal_test_ordinary";
    private static final String HUD = "temporal_test_hud";
    private static final InputSystem.InputType KEYBOARD = InputSystem.InputType.KEYBOARD;

    @AfterEach void cleanUp() {
        InputSystem.cancelRebind();
        InputSystem.removeKeyBinding(ESCAPE);
        InputSystem.removeKeyBinding(ORDINARY);
        InputSystem.removeKeyBinding(HUD);
        InputSystem.clearModifierSnapshotsForTesting();
    }

    @Test void rawInputDispatchesOnlyTheOptedInBindingAndNormalDispatchDoesNotRepeatIt() {
        var escapeCalls = new AtomicInteger();
        var ordinaryCalls = new AtomicInteger();
        registerEscape(escapeCalls);
        InputSystem.addKeyBinding(ORDINARY, combo(InputConstants.KEY_R), ignored -> ordinaryCalls.incrementAndGet());
        try (var ignored = raw(InputConstants.KEY_R, InputConstants.PRESS, true)) {
            assertEquals(1, escapeCalls.get());
            assertEquals(0, ordinaryCalls.get(), "A canceled raw event must not dispatch ordinary skills");
            InputSystem.dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, InputConstants.MOD_ALT);
            assertEquals(1, escapeCalls.get());
            assertEquals(1, ordinaryCalls.get());
        }
        InputSystem.dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, InputConstants.MOD_ALT);
        assertEquals(2, escapeCalls.get(), "Deduplication must end with the raw event");
    }

    @Test void currentKeyboardAndMouseRebindingsAreUsedImmediately() {
        var calls = new AtomicInteger();
        registerEscape(calls);
        InputSystem.updateKeyBinding(ESCAPE, combo(InputConstants.KEY_J));
        try (var ignored = raw(InputConstants.KEY_R, InputConstants.PRESS, true)) {
            assertEquals(0, calls.get());
        }
        try (var ignored = raw(InputConstants.KEY_J, InputConstants.PRESS, true)) {
            assertEquals(1, calls.get());
        }
        InputSystem.updateKeyBinding(ESCAPE, InputSystem.combo(InputSystem.InputType.MOUSE,
                InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.PRESS, InputConstants.MOD_ALT, true));
        try (var ignored = InputSystem.beginTimeIndependentInput(InputSystem.InputType.MOUSE,
                InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.PRESS, InputConstants.MOD_ALT, true)) {
            InputSystem.dispatch(InputSystem.InputType.MOUSE, InputConstants.MOUSE_BUTTON_RIGHT,
                    InputConstants.PRESS, InputConstants.MOD_ALT);
            assertEquals(2, calls.get());
        }
    }

    @Test void frozenGameplayKeepsTimeIndependentBindingsButSuppressesOrdinaryOnes() {
        var independent = new AtomicInteger();
        var ordinary = new AtomicInteger();
        registerEscape(independent);
        InputSystem.addKeyBinding(ORDINARY, combo(InputConstants.KEY_R), ignored -> ordinary.incrementAndGet());
        try (var ignored = InputSystem.beginTimeIndependentInput(KEYBOARD, InputConstants.KEY_R,
                InputConstants.PRESS, InputConstants.MOD_ALT, true, true)) {
            InputSystem.dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, InputConstants.MOD_ALT);
            assertEquals(1, independent.get());
            assertEquals(0, ordinary.get());
        }
        InputSystem.dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, InputConstants.MOD_ALT);
        assertEquals(2, independent.get());
        assertEquals(1, ordinary.get());
    }

    @Test void userDisableScreenHudRebindingAndEligibilityRemainAuthoritative() {
        var calls = new AtomicInteger();
        registerEscape(calls);
        try (var ignored = raw(InputConstants.KEY_R, InputConstants.PRESS, false)) {
            assertEquals(0, calls.get());
        }
        UiInputContext.run(() -> {
            try (var ignored = raw(InputConstants.KEY_R, InputConstants.PRESS, true)) {
                assertEquals(0, calls.get());
            }
        });
        InputSystem.beginRebind(ESCAPE, () -> {});
        try (var ignored = raw(InputConstants.KEY_R, InputConstants.PRESS, true)) {
            assertEquals(0, calls.get());
        }
        InputSystem.cancelRebind();
        InputSystem.addExclusiveKeyBinding(HUD, combo(InputConstants.KEY_R), ignored -> {}, () -> true);
        try (var ignored = raw(InputConstants.KEY_R, InputConstants.PRESS, true)) {
            assertEquals(0, calls.get());
        }
        InputSystem.removeKeyBinding(HUD);
        InputSystem.markTimeIndependentKeyBinding(ESCAPE, () -> false);
        try (var ignored = raw(InputConstants.KEY_R, InputConstants.PRESS, true)) {
            assertEquals(0, calls.get());
        }
        InputSystem.markTimeIndependentKeyBinding(ESCAPE, () -> true);
        UiInputContext.run(() -> InputSystem.setKeyBindingEnabled(ESCAPE, false));
        try (var ignored = raw(InputConstants.KEY_R, InputConstants.PRESS, true)) {
            assertEquals(0, calls.get());
        }
    }

    @Test void releaseRetainsPressModifiersAndNestedScopesRestoreTheOuterDeduplication() {
        var phases = new ArrayList<Integer>();
        InputSystem.addKeyBinding(ESCAPE, InputSystem.combo(KEYBOARD, InputConstants.KEY_R,
                InputSystem.ANY_ACTION, InputConstants.MOD_ALT, true), event -> phases.add(event.action()));
        InputSystem.markTimeIndependentKeyBinding(ESCAPE, () -> true);
        try (var outer = raw(InputConstants.KEY_R, InputConstants.PRESS, true)) {
            try (var inner = InputSystem.beginTimeIndependentInput(KEYBOARD, InputConstants.KEY_R,
                    InputConstants.RELEASE, 0, true)) {
                assertEquals(InputConstants.MOD_ALT, InputSystem.modifiersForDispatch(
                        KEYBOARD, InputConstants.KEY_R, InputConstants.RELEASE, 0));
                InputSystem.dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.RELEASE, InputConstants.MOD_ALT);
            }
            InputSystem.dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, InputConstants.MOD_ALT);
            assertEquals(List.of(InputConstants.PRESS, InputConstants.RELEASE), phases);
        }
    }

    @Test void failedEarlyHandlerClosesItsScopeBeforePropagating() {
        InputSystem.addKeyBinding(ESCAPE, combo(InputConstants.KEY_R), ignored -> {
            throw new IllegalStateException("fixture");
        });
        InputSystem.markTimeIndependentKeyBinding(ESCAPE, () -> true);
        assertThrows(IllegalStateException.class, () -> raw(InputConstants.KEY_R, InputConstants.PRESS, true));
        var calls = new AtomicInteger();
        InputSystem.addKeyBinding(ESCAPE, combo(InputConstants.KEY_R), ignored -> calls.incrementAndGet());
        InputSystem.dispatch(KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, InputConstants.MOD_ALT);
        assertEquals(1, calls.get());
    }

    private static void registerEscape(AtomicInteger calls) {
        InputSystem.addKeyBinding(ESCAPE, combo(InputConstants.KEY_R), ignored -> calls.incrementAndGet());
        InputSystem.markTimeIndependentKeyBinding(ESCAPE, () -> true);
    }

    private static InputSystem.KeyCombination combo(int key) {
        return InputSystem.combo(KEYBOARD, key, InputConstants.PRESS, InputConstants.MOD_ALT, true);
    }

    private static InputSystem.TemporalDispatchScope raw(int key, int action, boolean gameplay) {
        return InputSystem.beginTimeIndependentInput(KEYBOARD, key, action, InputConstants.MOD_ALT, gameplay);
    }
}
