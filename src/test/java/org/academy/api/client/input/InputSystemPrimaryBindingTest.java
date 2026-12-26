package org.academy.api.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class InputSystemPrimaryBindingTest {
    private static final String TEST_BINDING = "input_system_test_use";

    @AfterEach
    void tearDown() {
        InputSystem.removeKeyBinding(TEST_BINDING);
    }

    @Test
    void baseUseAndToggleBindingsTakePriorityOverBranches() {
        assertTrue(InputSystem.primaryBindingPriority("vector_blast_use", "vector_blast")
                < InputSystem.primaryBindingPriority("vector_blast_pull_start", "vector_blast"));
        assertTrue(InputSystem.primaryBindingPriority(
                "kinetic_energy_applied_toggle", "kinetic_energy_applied")
                < InputSystem.primaryBindingPriority(
                "kinetic_energy_applied_block_break_toggle", "kinetic_energy_applied"));
    }

    @Test
    void baseStartAndEndRemainOnePrimaryMaintainedGesture() {
        assertEquals(InputSystem.primaryBindingPriority("railgun_start", "railgun"), InputSystem.primaryBindingPriority("railgun_end", "railgun"));
    }

    @Test
    void chargeAndReleaseRemainOnePrimaryMaintainedGesture() {
        assertEquals(
                InputSystem.primaryBindingPriority("plasma_generation_charge", "plasma_generation"),
                InputSystem.primaryBindingPriority("plasma_generation_release", "plasma_generation")
        );
    }

    @Test
    void selectedCastForwardsBothGuidedStompPhasesWithoutTriggeringBranches() {
        var skill = Identifier.fromNamespaceAndPath("academy", "dir_strike");
        var type = InputSystem.InputType.KEYBOARD;
        var press = InputSystem.combo(type, InputConstants.KEY_N, InputConstants.PRESS, 0, true);
        var release = InputSystem.withAction(press, InputConstants.RELEASE);
        var calls = new ArrayList<String>();
        for (var separator : List.of("_", ".")) {
            var prefix = skill.getPath() + separator;
            try {
                InputSystem.addKeyBinding(prefix + "branch_press", press, _ -> calls.add("branch"));
                InputSystem.addKeyBinding(prefix + "press", press, _ -> calls.add("press"));
                InputSystem.addKeyBinding(prefix + "release", release, _ -> calls.add("release"));
                InputSystem.addExclusiveKeyBinding("test_hud_selected",
                        InputSystem.combo(type, InputConstants.KEY_C, InputSystem.ANY_ACTION, 0, true),
                        event -> InputSystem.triggerPrimaryBindingForSkill(skill, event), () -> true);
                InputSystem.dispatch(type, InputConstants.KEY_C, InputConstants.PRESS, 0);
                InputSystem.dispatch(type, InputConstants.KEY_C, InputConstants.RELEASE, 0);
                InputSystem.cancelMaintainedKeyBindings();
                assertEquals(List.of("press", "release"), calls);
            } finally {
                calls.clear();
                InputSystem.removeKeyBinding("test_hud_selected");
                InputSystem.removeKeyBinding(prefix + "branch_press");
                InputSystem.removeKeyBinding(prefix + "press");
                InputSystem.removeKeyBinding(prefix + "release");
            }
        }
    }

    @Test
    void selectedCastStopsOnceOnScreenCancellationOrWhenHudCloses() {
        var skill = Identifier.fromNamespaceAndPath("academy", "dir_strike");
        var press = InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_N, InputConstants.PRESS, 0, true);
        var mouse = InputSystem.InputType.MOUSE;
        var button = InputConstants.MOUSE_BUTTON_RIGHT;
        var hud = new AtomicBoolean(true);
        var calls = new ArrayList<String>();
        try {
            InputSystem.addKeyBinding("dir_strike_press", press, _ -> calls.add("press"));
            InputSystem.addKeyBinding("dir_strike_release", InputSystem.withAction(press, InputConstants.RELEASE),
                    _ -> calls.add("release"));
            InputSystem.addExclusiveKeyBinding("test_hud_selected",
                    InputSystem.combo(mouse, button, InputSystem.ANY_ACTION, 0, true),
                    event -> InputSystem.triggerPrimaryBindingForSkill(skill, event), hud::get);
            InputSystem.dispatch(mouse, button, InputConstants.PRESS, 0);
            InputSystem.cancelMaintainedKeyBindings();
            assertEquals(List.of("press", "release"), calls);
            InputSystem.dispatch(mouse, button, InputConstants.RELEASE, 0);
            assertEquals(List.of("press", "release"), calls);

            InputSystem.dispatch(mouse, button, InputConstants.PRESS, 0);
            hud.set(false);
            InputSystem.dispatch(mouse, button, InputConstants.RELEASE, 0);
            assertEquals(List.of("press", "release", "press", "release"), calls);
        } finally {
            InputSystem.removeKeyBinding("test_hud_selected");
            InputSystem.removeKeyBinding("dir_strike_press");
            InputSystem.removeKeyBinding("dir_strike_release");
        }
    }

    @Test
    void gestureMatchingIgnoresPhaseButKeepsModifiers() {
        InputSystem.addKeyBinding(
                TEST_BINDING,
                InputSystem.combo(
                        InputSystem.InputType.MOUSE,
                        InputConstants.MOUSE_BUTTON_LEFT,
                        InputConstants.RELEASE,
                        InputConstants.MOD_ALT
                ),
                ignored -> {
                }
        );

        assertTrue(InputSystem.matchesKeyBindingGesture(
                TEST_BINDING,
                new InputSystem.BindingContext(
                        InputSystem.InputType.MOUSE,
                        InputConstants.MOUSE_BUTTON_LEFT,
                        InputConstants.PRESS,
                        InputConstants.MOD_ALT
                )
        ));
        assertFalse(InputSystem.matchesKeyBindingGesture(
                TEST_BINDING,
                new InputSystem.BindingContext(
                        InputSystem.InputType.MOUSE,
                        InputConstants.MOUSE_BUTTON_LEFT,
                        InputConstants.PRESS,
                        InputConstants.MOD_CONTROL
                )
        ));
    }

    @Test
    void unboundBindingIsSafelyInactive() {
        InputSystem.addKeyBinding(
                TEST_BINDING,
                InputSystem.unbound(InputSystem.combo(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_Y,
                        InputConstants.PRESS,
                        0
                )),
                ignored -> {
                }
        );

        var binding = InputSystem.getKeyBinding(TEST_BINDING);
        assertNotNull(binding);
        assertTrue(binding.unbound());
        assertEquals("None", InputSystem.formatKeyCombination(binding));
        assertFalse(InputSystem.matchesKeyBindingGesture(
                TEST_BINDING,
                new InputSystem.BindingContext(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_Y,
                        InputConstants.PRESS,
                        0
                )
        ));
    }
}
