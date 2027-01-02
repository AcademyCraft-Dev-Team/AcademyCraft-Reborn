package org.academy.internal.common.ability.external;

import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.external.ExternalAbilityProvider;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ExternalAbilityLifetimeTest {
    @Test
    void nativeChargeAndCleanupExtendTheSessionPastTheRequestedActivePhase() {
        var clock = new AtomicLong();
        var ticks = new AtomicInteger();
        var stops = new AtomicInteger();
        var prepared = new ExternalAbilityProvider.Prepared() {
            @Override
            public long generation() {
                return 1;
            }

            @Override
            public int lifetimeTicks(int requested) {
                return 40 + requested + 2;
            }

            @Override
            public AbilityExecutionHandle start() {
                throw new AssertionError("Preflight must not start effects");
            }
        };
        int lifetime = ExternalAbilityRuntime.preparedLifetime(prepared, 20);
        assertEquals(62, lifetime);
        var lease = new ExternalAbilityLease(clock::get, () -> {
        }, () -> "", new AbilityExecutionHandle() {
            @Override
            public boolean tick() {
                ticks.incrementAndGet();
                return true;
            }

            @Override
            public void stop() {
                stops.incrementAndGet();
            }
        }, lifetime);
        assertTrue(lease.tick());
        clock.set(20);
        assertTrue(lease.tick());
        clock.set(61);
        assertTrue(lease.tick());
        clock.set(62);
        assertFalse(lease.tick());
        assertEquals(3, ticks.get());
        assertEquals(1, stops.get());
    }

    @Test
    void legacyProvidersKeepTheirRequestedLifetimeAndInvalidNativeLifetimesFailBeforeStart() {
        var legacy = new ExternalAbilityProvider.Prepared() {
            @Override
            public long generation() {
                return 1;
            }

            @Override
            public AbilityExecutionHandle start() {
                throw new AssertionError("Preflight must not start effects");
            }
        };
        assertEquals(20, ExternalAbilityRuntime.preparedLifetime(legacy, 20));
        for (int invalid : new int[]{0, 1201}) {
            var prepared = new ExternalAbilityProvider.Prepared() {
                @Override
                public long generation() {
                    return 1;
                }

                @Override
                public int lifetimeTicks(int requested) {
                    return invalid;
                }

                @Override
                public AbilityExecutionHandle start() {
                    throw new AssertionError("Invalid lifetime must not start effects");
                }
            };
            assertThrows(IllegalArgumentException.class, () -> ExternalAbilityRuntime.preparedLifetime(prepared, 20));
        }
    }
}
