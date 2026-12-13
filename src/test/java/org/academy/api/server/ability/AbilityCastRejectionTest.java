package org.academy.api.server.ability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AbilityCastRejectionTest {
    @Test
    void rejectionCarriesOnlyFailureResultsAndPreservesTheDiagnostic() {
        var busy = new IllegalStateException("Timeline already reserved");
        var rejection = new AbilityCastRejection(AbilityCastResult.BUSY, busy);
        assertSame(AbilityCastResult.BUSY, rejection.result());
        assertSame(busy, rejection.getCause());
        assertThrows(IllegalArgumentException.class, () -> new AbilityCastRejection(AbilityCastResult.ACCEPTED));
        assertThrows(NullPointerException.class, () -> new AbilityCastRejection(null));
    }
}
