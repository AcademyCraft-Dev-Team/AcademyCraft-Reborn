package org.academy.internal.client.ability.aeromanip;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HighSpeedJetHighlightClientTest {
    @Test
    void highlightsPersistentEntityTargetsOnly() {
        assertTrue(HighSpeedJetHighlightClient.containsEntityId(7, Set.of(7, 9)));
        assertFalse(HighSpeedJetHighlightClient.containsEntityId(7, Set.of(9)));
    }

    @Test
    void ignoresUnassignedEntityId() {
        // Entity#getId throws while the id is 0, so an unassigned id must never match.
        assertFalse(HighSpeedJetHighlightClient.containsEntityId(0, Set.of(0)));
        assertFalse(HighSpeedJetHighlightClient.containsEntityId(0, Set.of()));
    }
}
