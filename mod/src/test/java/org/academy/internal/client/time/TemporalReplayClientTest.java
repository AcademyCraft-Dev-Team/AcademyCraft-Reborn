package org.academy.internal.client.time;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.time.TemporalTimeline.Mode;
import org.academy.api.server.time.TemporalTimeline.Profile;
import org.academy.internal.common.network.TemporalReplayState;
import org.academy.internal.common.network.TemporalVisualFields;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.academy.internal.common.network.TemporalVisualFields.PARTICLE;
import static org.junit.jupiter.api.Assertions.*;

class TemporalReplayClientTest {
    private static final ResourceLocation LEVEL = ResourceLocation.withDefaultNamespace("overworld");
    private final TemporalReplayClient.Tracks tracks = new TemporalReplayClient.Tracks();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    @Test
    void independentCursorsSurviveOtherAreasSeekingBranchingAndClosing() {
        area(first, 0, Mode.RECORDING, 40);
        area(second, 20, Mode.RECORDING, 12);
        var left = tracks.find(null, 4, 0, 0);
        assertNotNull(left);
        var right = tracks.find(null, 20, 0, 0);
        assertNotNull(right);
        assertNull(tracks.find(null, 5, 0, 0));
        assertEquals(first, left.id());
        assertEquals(second, right.id());
        area(first, 0, Mode.REWINDING, 38);
        assertTrue(left.playing());
        assertFalse(right.playing());
        assertEquals(39, left.time(0.5F));
        area(second, 20, Mode.REWINDING, 11.5);
        assertEquals(11.75, right.time(0.5F));
        assertEquals(39, left.time(0.5F));
        area(first, 0, Mode.RECORDING, 38);
        assertFalse(left.playing());
        area(first, 0, Mode.CLOSED, 38);
        assertNull(tracks.find(null, 0, 0, 0));
        assertSame(right, tracks.find(null, 20, 0, 0));
        assertEquals(11.75, right.time(0.5F));
    }

    @Test
    void explicitSubjectTakesPriorityAndDoesNotCarryAnimationFramesToAnotherTrack() {
        var actor = UUID.randomUUID();
        var other = UUID.randomUUID();
        area(first, 0, Mode.RECORDING, 5);
        tracks.receive(new TemporalReplayState(LEVEL, second, Mode.RECORDING, 0, 5, actor, Vec3.ZERO, 0));
        var actorTrack = tracks.find(actor, 0, 0, 0);
        assertNotNull(actorTrack);
        assertEquals(second, actorTrack.id());
        var otherTrack = tracks.find(other, 0, 0, 0);
        assertNotNull(otherTrack);
        assertEquals(first, otherTrack.id());
        assertNull(tracks.find(null, 100, 0, 0));
        try {
            var firstHistory = TemporalAnimationHistory.recording(other, first);
            assertNotNull(firstHistory);
            firstHistory.store(new TemporalAnimationHistory.Frame(5));
            var secondHistory = TemporalAnimationHistory.recording(actor, second);
            assertNotNull(secondHistory);
            secondHistory.store(new TemporalAnimationHistory.Frame(5));
            area(first, 0, Mode.REWINDING, 4);
            area(first, 0, Mode.RECORDING, 4);
            assertNull(firstHistory.at(5));
            assertNotNull(secondHistory.at(5));
            assertSame(secondHistory, TemporalAnimationHistory.recording(actor, second));
            tracks.receive(new TemporalReplayState(LEVEL, second, Mode.CLOSED, 0, 5, actor, Vec3.ZERO, 0));
            var fallbackTrack = tracks.find(actor, 0, 0, 0);
            assertNotNull(fallbackTrack);
            assertEquals(first, fallbackTrack.id());
            var moved = TemporalAnimationHistory.recording(actor, first);
            assertNotNull(moved);
            assertNull(moved.at(5));
            assertNotSame(moved, TemporalAnimationHistory.recording(actor, second));
        } finally {
            TemporalAnimationHistory.forget(first);
            TemporalAnimationHistory.forget(second);
        }
    }

    @Test
    void dimensionCoversDistantPositionsAndExemptsOnlyItsOwnParticlePause() {
        tracks.receive(new TemporalReplayState(LEVEL, first, Mode.PAUSED, 9, 10, null, Vec3.ZERO, 0, Profile.WORLD));
        var dimension = tracks.find(null, 25_000_000, -64, 11_000_000);
        assertNotNull(dimension);
        assertSame(dimension, tracks.find(UUID.randomUUID(), 0, 64, 0));
        assertTrue(dimension.spatial());
        assertTrue(dimension.world());
        var pause = new TemporalVisualFields.Field(PARTICLE, 0, 0, 0, 0, 0);
        var slow = new TemporalVisualFields.Field(PARTICLE, 0.5, 0, 0, 0, 0);
        var local = new TemporalVisualFields.Field(PARTICLE, 0, 0, 0, 0, 4);
        var fields = new TemporalVisualFields.Field[]{pause, slow, local};
        assertEquals(0.5, TemporalSpatialPresentation.scale(fields, PARTICLE, 100, 0, 0, dimension::matches));
        assertEquals(0, TemporalSpatialPresentation.scale(fields, PARTICLE, 0, 0, 0, dimension::matches));
    }

    private void area(UUID id, double x, Mode mode, double time) {
        tracks.receive(new TemporalReplayState(LEVEL, id, mode, 0, time, null, new Vec3(x, 0, 0), 4));
    }
}
