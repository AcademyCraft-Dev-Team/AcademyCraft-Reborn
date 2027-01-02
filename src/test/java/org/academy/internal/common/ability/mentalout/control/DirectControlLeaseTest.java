package org.academy.internal.common.ability.mentalout.control;

import net.minecraft.resources.Identifier;
import org.academy.internal.common.ability.mentalout.control.PlayerControlSessionManager.DirectControlLease;
import org.academy.api.common.entitycontrol.*;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class DirectControlLeaseTest {
    private static final Identifier DIMENSION = Identifier.withDefaultNamespace("overworld");
    private final MentalControlRuntime.LeaseTable table = new MentalControlRuntime.LeaseTable();
    private final UUID subject = UUID.randomUUID();
    private long now;
    private boolean allowed = true;

    private UUID grant(int priority, long expiresAt, ControlDirective directive) {
        var domains = new EnumMap<ControlDomain, ControlDirective>(ControlDomain.class);
        for (var domain : directive.domains()) domains.put(domain, directive);
        return table.add(new MentalControlRuntime.LeaseInput(
                UUID.randomUUID(), subject, Identifier.fromNamespaceAndPath("academy", "direct_test"),
                priority, expiresAt, DIMENSION, DIMENSION, domains));
    }

    @Test
    void acquisitionReleasesAnIneffectiveHandleAndPreservesTheWinner() {
        var winner = grant(2, 100, new ControlDirective.LookAt(UUID.randomUUID()));
        var handle = new DirectHandle();
        assertNull(DirectControlLease.acquire(handle, () -> allowed));
        assertEquals(1, handle.closes);
        assertFalse(table.isActive(handle.id()));
        assertTrue(table.isActive(winner));
    }

    @Test
    void observedPreemptionCannotReactivateOldInputWhenTheWinnerLeaves() {
        var handle = new DirectHandle();
        try (var lease = Objects.requireNonNull(DirectControlLease.acquire(handle, () -> allowed))) {
            assertTrue(lease.isEffective());
            var winner = grant(2, 100, new ControlDirective.FreezeAi());
            assertEquals(ControlState.PREEMPTED, handle.state());
            assertFalse(lease.isEffective());
            table.remove(winner);
            assertTrue(handle.isEffective());
            assertFalse(lease.isEffective());
        }
        assertEquals(1, handle.closes);
    }

    @Test
    void policyRevocationRequiresANewSessionEvenWhenTheGrantIsStillActive() {
        var handle = new DirectHandle();
        try (var lease = Objects.requireNonNull(DirectControlLease.acquire(handle, () -> allowed))) {
            allowed = false;
            assertFalse(lease.isEffective());
            allowed = true;
            assertTrue(handle.isEffective());
            assertFalse(lease.isEffective());
        }
        assertEquals(1, handle.closes);
    }

    @Test
    void failedPolicyLookupReleasesTheAcquiredHandle() {
        var handle = new DirectHandle();
        assertNull(DirectControlLease.acquire(handle, () -> {
            throw new IllegalStateException();
        }));
        assertFalse(table.isActive(handle.id()));
        assertEquals(1, handle.closes);
    }

    @Test
    void aFailedRecheckEndsTheLeaseUntilCleanup() {
        var handle = new DirectHandle();
        try (var lease = Objects.requireNonNull(DirectControlLease.acquire(handle, () -> {
            if (now == 1) throw new IllegalStateException();
            return true;
        }))) {
            now = 1;
            assertFalse(lease.isEffective());
            now = 2;
            assertFalse(lease.isEffective());
        }
        assertEquals(1, handle.closes);
    }

    @Test
    void expiryEndsInputEvenBeforeTableCleanup() {
        var handle = new DirectHandle();
        try (var lease = Objects.requireNonNull(DirectControlLease.acquire(handle, () -> allowed))) {
            now = 19;
            assertTrue(lease.isEffective());
            now = 20;
            assertFalse(lease.isEffective());
        }
        assertFalse(table.isActive(handle.id()));
    }

    @Test
    void independentDomainsCoexistAndClosingOnlyReleasesTheDirectLeaseOnce() {
        var handle = new DirectHandle();
        var lease = Objects.requireNonNull(DirectControlLease.acquire(handle, () -> allowed));
        var other = grant(2, 100, new ControlDirective.ImpressionAlliance());
        assertTrue(lease.isEffective());
        lease.close();
        lease.close();
        assertFalse(lease.isEffective());
        assertEquals(1, handle.closes);
        assertTrue(table.isActive(other));
    }

    private final class DirectHandle implements ControlHandle {
        private final UUID id = grant(1, 20, new ControlDirective.DirectControl());
        private int closes;

        @Override
        public UUID id() {
            return id;
        }

        @Override
        public boolean isClosed() {
            return !table.isActive(id);
        }

        @Override
        public ControlState state() {
            if (isClosed()) return ControlState.CANCELLED;
            return table.effectiveDomains(id, now).containsAll(ControlCapability.DIRECT_CONTROL.domains())
                    ? ControlState.ACTIVE : ControlState.PREEMPTED;
        }

        @Override
        public void close() {
            closes++;
            table.remove(id);
        }
    }
}
