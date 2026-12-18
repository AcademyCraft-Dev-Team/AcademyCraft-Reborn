package org.academy.internal.client.render.entitycut;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CutRenderReadinessTest {
    @Test
    void bothHalvesAndEveryMaterialMustHaveDrawnBeforeHiding() {
        var readiness = new CutRenderReadiness(4);
        readiness.submitted(0);
        readiness.submitted(1);
        readiness.submitted(1);
        assertFalse(readiness.ready());
        readiness.submitted(3);
        assertFalse(readiness.ready());
        readiness.submitted(2);
        assertTrue(readiness.ready());
        readiness.fail();
        assertFalse(readiness.ready());
        readiness.submitted(0);
        assertFalse(readiness.ready());
    }
}
