package org.academy.internal.server.entity;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CommittedDeathNotificationsTest {
    private final CommittedDeathNotifications.Dispatcher dispatcher = new CommittedDeathNotifications.Dispatcher();
    private final Object target = new Object();
    private final Object source = new Object();
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    void withoutHackOnlyMissedCommittedDeathsArePosted() {
        dispatcher.run(target, source, () -> {
        }, () -> false, calls::incrementAndGet);
        assertEquals(0, calls.get());
        dispatcher.run(target, source, () -> {
        }, () -> true, () -> {
            assertFalse(dispatcher.delivering(target, source));
            calls.incrementAndGet();
        });
        assertEquals(1, calls.get());
    }

    @Test
    void vanillaDeliveryAndCancellationNeverProduceAnotherEvent() {
        for (boolean enhanced : new boolean[]{false, true}) {
            dispatcher.enhanced = enhanced;
            for (boolean cancelled : new boolean[]{false, true}) {
                calls.set(0);
                dispatcher.run(target, source, () -> {
                    assertEquals(cancelled, dispatcher.notifyVanilla(target, source, () -> {
                        calls.incrementAndGet();
                        assertFalse(dispatcher.delivering(target, source));
                        return cancelled;
                    }));
                    assertTrue(dispatcher.notifyVanilla(target, source, () -> fail("Duplicate vanilla post")));
                }, () -> !cancelled, () -> fail("Duplicate fallback"));
                assertEquals(1, calls.get());
            }
        }
    }

    @Test
    void enhancedDeliveryIsScopedAndReentryCannotPostTwice() {
        dispatcher.enhanced = true;
        dispatcher.run(target, source, () -> {
        }, () -> true, () -> {
            calls.incrementAndGet();
            assertTrue(dispatcher.delivering(target, source));
            assertFalse(dispatcher.delivering(target, new Object()));
            dispatcher.run(target, source, () -> fail("Reentered"), () -> true, calls::incrementAndGet);
            var nested = new Object();
            dispatcher.run(nested, source, () -> {
            }, () -> true, () -> {
                assertTrue(dispatcher.delivering(nested, source));
                assertFalse(dispatcher.delivering(target, source));
            });
            assertTrue(dispatcher.delivering(target, source));
        });
        assertEquals(1, calls.get());
        assertFalse(dispatcher.delivering(target, source));
    }

    @Test
    void failureReleasesTheAttempt() {
        dispatcher.enhanced = true;
        assertThrows(IllegalStateException.class, () -> dispatcher.run(target, source,
                () -> {
                }, () -> true, () -> {
                    throw new IllegalStateException();
                }));
        assertFalse(dispatcher.delivering(target, source));
        dispatcher.run(target, source, () -> {
        }, () -> true, calls::incrementAndGet);
        assertEquals(1, calls.get());
    }
}
