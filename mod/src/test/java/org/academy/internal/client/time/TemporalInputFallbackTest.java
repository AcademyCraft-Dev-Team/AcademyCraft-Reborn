package org.academy.internal.client.time;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.academy.api.client.input.InputSystem;
import org.academy.internal.server.time.TemporalBoundaryProtection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class TemporalInputFallbackTest {
    private static void verifyDispatch(boolean enhanced) {
        var routed = new AtomicInteger();
        var closed = new AtomicInteger();
        var attacks = new AtomicInteger();
        var vanilla = new AtomicInteger();
        Supplier<TemporalClientRuntime.InputBoundaryScope> open = () ->
                routedScope(closed, callback -> routed.incrementAndGet());
        Runnable mixin = () -> TemporalClientRuntime.routeInputFallback(open, () -> {
            assertTrue(TemporalClientRuntime.inputRouted());
            vanilla.incrementAndGet();
        });
        if (enhanced) {
            try (var ignored = open.get()) {
                mixin.run();
            }
            attacks.incrementAndGet();
        } else {
            mixin.run();
        }
        TemporalClientRuntime.runInputFallback(attacks::incrementAndGet);
        assertEquals(1, attacks.get());
        assertEquals(1, routed.get());
        assertEquals(1, closed.get());
        assertEquals(1, vanilla.get());
        assertFalse(TemporalClientRuntime.inputRouted());
    }

    private static TemporalClientRuntime.InputBoundaryScope routedScope(
            AtomicInteger closed, Consumer<CallbackInfo> dispatch) {
        return new TemporalClientRuntime.InputBoundaryScope(new InputSystem.TemporalDispatchScope() {
            @Override
            public void close() {
                closed.incrementAndGet();
            }

            @Override
            public void abort() {
                close();
            }
        }).route(dispatch);
    }

    @AfterEach
    void resetMarkers() throws ReflectiveOperationException {
        var input = TemporalClientRuntime.class.getDeclaredField("inputHookActive");
        input.setAccessible(true);
        input.setBoolean(null, false);
        var boundary = TemporalBoundaryProtection.class.getDeclaredField("boundaryHookActive");
        boundary.setAccessible(true);
        boundary.setBoolean(null, false);
        assertFalse(TemporalClientRuntime.inputRouted());
    }

    @Test
    void standaloneAndTransformedInputsEachRouteOneEventAndOneAttack() {
        verifyDispatch(false);
        TemporalClientRuntime.markInputHookActive();
        assertTrue(TemporalBoundaryProtection.useMixinBoundary());
        verifyDispatch(true);
    }

    @Test
    void movementIsRestoredForImmunePlayersOnlyWhileFallbackOwnsIt() {
        var input = new ClientInput();
        var keys = new Input(true, false, false, false, true, false, false);
        var motion = new Vec2(1, 0);
        Runnable change = () -> {
            input.keyPresses = keys;
            input.moveVector = motion;
        };
        TemporalClientRuntime.guardMovementUpdate(input, true, change);
        assertSame(Input.EMPTY, input.keyPresses);
        assertSame(Vec2.ZERO, input.getMoveVector());
        TemporalClientRuntime.guardMovementUpdate(input, false, change);
        assertSame(keys, input.keyPresses);
        TemporalClientRuntime.markInputHookActive();
        TemporalClientRuntime.guardMovementUpdate(input, true, () -> input.moveVector = Vec2.ZERO);
        assertSame(Vec2.ZERO, input.getMoveVector());
    }

    @Test
    void consumedAndFailedHandlersCloseTheFallbackAndRestoreTheOuterScope() {
        var closed = new AtomicInteger();
        TemporalClientRuntime.routeInputFallback(() -> routedScope(closed, CallbackInfo::cancel),
                () -> fail("consumed input reached vanilla"));
        assertFalse(TemporalClientRuntime.inputRouted());
        assertThrows(IllegalStateException.class, () -> TemporalClientRuntime.routeInputFallback(
                () -> routedScope(closed, callback -> {
                }), () -> {
                    TemporalClientRuntime.routeInputFallback(() -> routedScope(closed, CallbackInfo::cancel),
                            () -> fail("nested input reached vanilla"));
                    assertTrue(TemporalClientRuntime.inputRouted());
                    throw new IllegalStateException();
                }));
        assertEquals(3, closed.get());
    }

    @Test
    void boundaryAndInputOwnershipAreIndependentAndCallbackWrappersDoNotStack() {
        var original = new CallbackInfo("tick", true);
        assertTrue(TemporalBoundaryProtection.useMixinBoundary());
        var fallback = TemporalBoundaryProtection.protectCallback(original, true);
        assertNotNull(fallback);
        fallback.cancel();
        assertFalse(original.isCancelled());
        TemporalBoundaryProtection.markBoundaryHookActive();
        assertTrue(TemporalClientRuntime.useMixinInput());
        assertFalse(TemporalBoundaryProtection.useMixinBoundary());
        var enhanced = TemporalBoundaryProtection.protectCallback(original, true);
        assertNotNull(enhanced);
        assertSame(enhanced, TemporalClientRuntime.protectInputFallback(enhanced));
        assertSame(enhanced, TemporalBoundaryProtection.protectCallback(enhanced, true));
        enhanced.cancel();
        assertFalse(original.isCancelled());
        original.cancel();
        assertTrue(original.isCancelled());
    }
}
