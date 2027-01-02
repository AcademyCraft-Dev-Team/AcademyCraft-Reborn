package org.academy.internal.server.time;

import org.academy.api.client.input.UiInputContext;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static org.junit.jupiter.api.Assertions.*;

class TemporalUiCancellationTest {
    @Test
    void unusedMixinCallbackRemainsNullWithOrWithoutImmunity() {
        assertNull(TemporalBoundaryProtection.protectCallback(null, true));
        assertNull(TemporalBoundaryProtection.protectCallback(null, false));
        UiInputContext.run(() -> assertNull(
                TemporalBoundaryProtection.protectCallback(null, true, UiInputContext::isActive)));
    }

    @Test
    void guiHudScopeForwardsCancellationAndRestoresNestedScopeAfterFailure() {
        var original = new CallbackInfo("keyPress", true);
        var proxy = TemporalBoundaryProtection.protectCallback(original, true, UiInputContext::isActive);
        assertNotNull(proxy);
        proxy.cancel();
        assertFalse(original.isCancelled());
        assertThrows(IllegalStateException.class, () -> UiInputContext.run(() -> {
            UiInputContext.run(proxy::cancel);
            assertTrue(original.isCancelled());
            throw new IllegalStateException("fixture");
        }));
        assertFalse(UiInputContext.isActive());
    }
}
