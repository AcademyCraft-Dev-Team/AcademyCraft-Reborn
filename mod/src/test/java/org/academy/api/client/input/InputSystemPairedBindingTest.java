package org.academy.api.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InputSystemPairedBindingTest {
    private static final String START = "paired_input_test_start";
    private static final String STOP = "paired_input_test_stop";
    private static final String UNRELATED = "paired_input_test_toggle";

    @AfterEach
    void tearDown() {
        InputSystem.removeKeyBinding(START);
        InputSystem.removeKeyBinding(STOP);
        InputSystem.removeKeyBinding(UNRELATED);
    }

    @Test
    void screenCancellationStopsLegacyPairOnceAndSuppressesLaterPhysicalRelease() {
        var starts = new AtomicInteger();
        var stops = new AtomicInteger();
        register(starts, stops);

        InputSystem.dispatchPairedBinding(START, context(InputConstants.PRESS));
        InputSystem.cancelMaintainedKeyBindings();
        InputSystem.dispatchPairedBinding(STOP, context(InputConstants.RELEASE));

        assertEquals(1, starts.get());
        assertEquals(1, stops.get());
    }

    @Test
    void physicalReleaseStopsArmedLegacyPairExactlyOnce() {
        var starts = new AtomicInteger();
        var stops = new AtomicInteger();
        register(starts, stops);

        InputSystem.dispatchPairedBinding(START, context(InputConstants.PRESS));
        InputSystem.dispatchPairedBinding(STOP, context(InputConstants.RELEASE));

        assertEquals(1, starts.get());
        assertEquals(1, stops.get());
    }

    @Test
    void unrelatedReleaseBindingIsNotCancelledWithActivePair() {
        var stops = new AtomicInteger();
        InputSystem.addKeyBinding(START, combo(InputConstants.PRESS), unused -> {
        });
        InputSystem.addKeyBinding(UNRELATED, combo(InputConstants.RELEASE),
                unused -> stops.incrementAndGet());

        InputSystem.dispatchPairedBinding(START, context(InputConstants.PRESS));
        InputSystem.cancelMaintainedKeyBindings();

        assertEquals(0, stops.get());
    }

    @Test
    void skillShortcutForwardsPressAndReleaseBeforeSecondaryActions() {
        var id = ResourceLocation.parse("academy:paired_input_test");
        var starts = new AtomicInteger();
        var stops = new AtomicInteger();
        var press = id.getPath() + "_press";
        var release = id.getPath() + "_release";
        var secondary = id.getPath() + "_mode";
        try {
            InputSystem.addKeyBinding(secondary, combo(InputConstants.PRESS), unused -> starts.addAndGet(10));
            InputSystem.addKeyBinding(press, combo(InputConstants.PRESS), unused -> starts.incrementAndGet());
            InputSystem.addKeyBinding(release, combo(InputConstants.RELEASE), unused -> stops.incrementAndGet());
            InputSystem.triggerPrimaryBindingForSkill(id, context(InputConstants.PRESS));
            InputSystem.triggerPrimaryBindingForSkill(id, context(InputConstants.RELEASE));
            assertEquals(1, starts.get());
            assertEquals(1, stops.get());
        } finally {
            InputSystem.removeKeyBinding(press);
            InputSystem.removeKeyBinding(release);
            InputSystem.removeKeyBinding(secondary);
        }
    }

    private static void register(AtomicInteger starts, AtomicInteger stops) {
        InputSystem.addKeyBinding(START, combo(InputConstants.PRESS), unused -> starts.incrementAndGet());
        InputSystem.addKeyBinding(STOP, combo(InputConstants.RELEASE), unused -> stops.incrementAndGet());
    }

    private static InputSystem.KeyCombination combo(int action) {
        return InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                InputConstants.KEY_G,
                action,
                GLFW.GLFW_MOD_ALT
        );
    }

    private static InputSystem.BindingContext context(int action) {
        return new InputSystem.BindingContext(
                InputSystem.InputType.KEYBOARD,
                InputConstants.KEY_G,
                action,
                GLFW.GLFW_MOD_ALT
        );
    }
}
