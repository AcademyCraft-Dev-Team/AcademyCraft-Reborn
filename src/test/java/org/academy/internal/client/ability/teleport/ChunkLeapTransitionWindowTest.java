package org.academy.internal.client.ability.teleport;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The transition-attribution window decides whether a dimension change is shown the chunk-leap loading
 * screen or the vanilla one. Getting it wrong either hides the vanilla screen for unrelated portal
 * trips, or fails to hide it for our own jump.
 */
class ChunkLeapTransitionWindowTest {
    @Test
    void holdsTheOldSceneUntilReadyAndRevealsTheNewSceneUnderBlur() {
        var first = ChunkLeapTransition.frame(0, -1);
        assertEquals(0, first.strength());
        var waiting = ChunkLeapTransition.frame(2_000, -1);
        assertEquals(1, waiting.strength());
        assertEquals(0, waiting.reveal());
        var switching = ChunkLeapTransition.frame(2_040, 40);
        assertTrue(switching.strength() > 0.9f);
        assertTrue(switching.reveal() > 0 && switching.reveal() < 1);
        var ready = ChunkLeapTransition.frame(2_200, 200);
        assertEquals(0, ready.strength());
        assertEquals(1, ready.reveal());
    }

    private static final long WINDOW = 15_000L;

    @Test
    void neverArmedMeansNoAttribution() {
        assertFalse(ChunkLeapTransition.withinWindow(Long.MIN_VALUE, 1_000L, WINDOW));
    }

    @Test
    void justArmedIsAttributed() {
        assertTrue(ChunkLeapTransition.withinWindow(1_000L, 1_000L, WINDOW));
    }

    @Test
    void insideTheWindowIsAttributed() {
        assertTrue(ChunkLeapTransition.withinWindow(1_000L, 1_000L + WINDOW, WINDOW));
    }

    @Test
    void pastTheWindowIsNotAttributed() {
        assertFalse(ChunkLeapTransition.withinWindow(1_000L, 1_000L + WINDOW + 1, WINDOW));
    }

    @Test
    void aClockThatWentBackwardsStillAttributes() {
        // System time can jump; a negative elapsed must not be read as "expired".
        assertTrue(ChunkLeapTransition.withinWindow(5_000L, 1_000L, WINDOW));
    }
}
