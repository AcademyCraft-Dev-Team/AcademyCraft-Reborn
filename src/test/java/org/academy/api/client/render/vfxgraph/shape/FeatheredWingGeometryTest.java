package org.academy.api.client.render.vfxgraph.shape;

import org.academy.api.common.arc.data.PropertyType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FeatheredWingGeometryTest {
    @Test void pairedShoulderElbowWristAndLayeredFlightFeathersFormAContinuousWing() {
        var pose = new FeatheredWingGeometry.Pose(1, 0, 0, 0);
        var right = FeatheredWingGeometry.skeleton(1, pose);
        var left = FeatheredWingGeometry.skeleton(-1, pose);
        assertTrue(right.shoulder().x < right.elbow().x && right.elbow().x < right.wrist().x
                && right.wrist().x < right.hand().x);
        assertEquals(right.wrist().x, -left.wrist().x);
        assertEquals(right.wrist().y, left.wrist().y);
        var primary = FeatheredWingGeometry.feather(1, pose, FeatheredWingGeometry.Row.PRIMARY, 0, 10);
        var covert = FeatheredWingGeometry.feather(1, pose, FeatheredWingGeometry.Row.UPPER_COVERT, 0, 6);
        assertTrue(covert.root().distance(right.shoulder()) < .15f);
        assertTrue(covert.tip().y > covert.root().y && covert.tip().x > covert.root().x,
                "Scapular feathers must bridge upward into the elbow rather than hang below a detached wing");
        assertEquals(0, primary.root().distance(right.wrist()), .0001);
        assertTrue(primary.root().distance(primary.tip()) > covert.root().distance(covert.tip()) * 2);
        var paths = FeatheredWingGeometry.paths(pose, 10, 8, 6, 16);
        assertEquals(60, paths.size());
        for (var path : paths) {
            var data = path.path().generate(path.resolution());
            for (var modifier : path.modifiers()) data = modifier.apply(data, 0);
            assertEquals(16, data.getFrames().size());
            assertTrue(data.getFrames().stream().allMatch(frame -> frame.position().isFinite()
                    && frame.tangent().isFinite() && frame.normal().isFinite()));
            assertTrue(data.getProperty(PropertyType.THICKNESS).stream().allMatch(width -> width > 0 && width < .5f));
        }
    }

    @Test void foldGuardAndDashArticulateTheSameFeathersInsteadOfAddingExhaustLines() {
        var row = FeatheredWingGeometry.Row.PRIMARY;
        var open = FeatheredWingGeometry.feather(1, new FeatheredWingGeometry.Pose(1, 0, 0, 0), row, 9, 10);
        var folded = FeatheredWingGeometry.feather(1, new FeatheredWingGeometry.Pose(0, 0, 0, 0), row, 9, 10);
        var guard = FeatheredWingGeometry.feather(1, new FeatheredWingGeometry.Pose(1, 0, 1, 0), row, 9, 10);
        var dash = FeatheredWingGeometry.feather(1, new FeatheredWingGeometry.Pose(1, 0, 0, 1), row, 9, 10);
        assertTrue(open.tip().x > 5);
        assertTrue(folded.tip().x < 1);
        assertTrue(guard.tip().z < -2 && guard.tip().x < open.tip().x);
        assertTrue(dash.tip().z > 5 && dash.tip().x < open.tip().x);
        assertThrows(IllegalArgumentException.class, () -> FeatheredWingGeometry.paths(
                new FeatheredWingGeometry.Pose(1, 0, 0, 0), Integer.MAX_VALUE, Integer.MAX_VALUE, 6, 16));
    }

    @Test void forwardFlightFoldsTowardTheFeetInsteadOfTheTorsoBackNormal() {
        var row = FeatheredWingGeometry.Row.PRIMARY;
        var hover = FeatheredWingGeometry.feather(1, new FeatheredWingGeometry.Pose(1, 0, 0, 1), row, 9, 10);
        var flight = FeatheredWingGeometry.feather(1, new FeatheredWingGeometry.Pose(1, 0, 0, 1, 1), row, 9, 10);
        assertTrue(hover.tip().z > 5, "Unbound NPC/action dash must retain its original local-backward fold");
        assertTrue(flight.tip().y < -3 && flight.tip().z < 1.5,
                "A horizontal torso needs tailward sweep with only a small arch over its back");
        assertEquals(hover.tip().x, flight.tip().x, .0001);
        assertEquals(0, FeatheredWingGeometry.flightBlend((float) Math.toRadians(20)), .0001);
        assertEquals(1, FeatheredWingGeometry.flightBlend((float) Math.toRadians(72.5)), .0001);
        assertEquals(.5f, FeatheredWingGeometry.flightBlend((float) Math.toRadians(46.25)), .0001);
        assertEquals(0, FeatheredWingGeometry.flightBlend(Float.NaN));
        var left = FeatheredWingGeometry.feather(-1, new FeatheredWingGeometry.Pose(1, 0, 0, 1, 1), row, 9, 10);
        assertEquals(-flight.tip().x, left.tip().x, .0001);
        assertEquals(flight.tip().y, left.tip().y, .0001);
    }
}
