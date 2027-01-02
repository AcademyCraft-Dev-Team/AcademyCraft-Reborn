package org.academy.internal.client.ability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionReplayTest {
    @Test
    void replayOnlyMissingEligibleActions() {
        assertTrue(ActionReplay.missing(true, false, false, 0));
        assertFalse(ActionReplay.missing(true, true, false, 0));
        assertFalse(ActionReplay.missing(false, false, false, 0));
        assertFalse(ActionReplay.missing(true, false, true, 0));
        assertFalse(ActionReplay.missing(true, false, false, 1));
    }
}
