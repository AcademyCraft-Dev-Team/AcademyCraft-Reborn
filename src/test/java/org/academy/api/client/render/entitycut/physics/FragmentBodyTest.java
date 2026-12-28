package org.academy.api.client.render.entitycut.physics;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.cut.MeshBisector;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FragmentBodyTest {
    private static final CollisionWorld EMPTY = bounds -> List.of();
    private static final AABB FLOOR = new AABB(-100, -2, -100, 100, 0, 100);

    @Test
    void queryFailureCanSuspendWithoutDroppingOrMovingVisibleGeometry() {
        var body = FragmentBody.create(cube(), new Vec3(0, 10, 0), new Vec3(2, 0, 0));
        body.step(.05, EMPTY);
        var position = body.snapshot().position();
        body.suspend();
        body.step(.05, EMPTY);
        assertTrue(body.isSleeping());
        assertTrue(body.isBudgetLimited());
        assertEquals(position, body.snapshot().position());
        assertEquals(position, body.interpolated(.5f).position());
        assertEquals(Vec3.ZERO, body.snapshot().linearVelocity());
    }

    @Test
    void freeFallUsesGravityAndInheritedVelocityWithoutInventingSpin() {
        var body = FragmentBody.create(cube(), new Vec3(0, 10, 0), new Vec3(2, 0, 0));
        for (int i = 0; i < 20; i++) body.step(.05, EMPTY);
        var state = body.snapshot();
        assertEquals(10 - FragmentBody.GRAVITY * .5, state.position().y, .12);
        assertEquals(2, state.position().x, .05);
        assertEquals(0, state.angularVelocity().length(), 1.0e-10);
        assertEquals(1, state.orientation().w(), 1.0e-8);
        assertFalse(state.sleeping());
    }

    @Test
    void aFallingCubeLandsOnTerrainAndSleepsWithinSixSeconds() {
        var body = FragmentBody.create(cube(), new Vec3(0, 2, 0), Vec3.ZERO);
        int contacts = 0;
        for (int i = 0; i < 120; i++) {
            body.step(.05, terrain(FLOOR));
            contacts += body.lastContactCount();
            assertTrue(body.bounds().minY > -.025, "Fragment penetrated the terrain: " + body.bounds());
        }
        assertTrue(contacts > 0);
        assertTrue(body.isSleeping(), () -> "Not asleep: " + body.snapshot());
        assertEquals(.5, body.snapshot().position().y, .025);
        assertEquals(0, body.snapshot().linearVelocity().length(), 1.0e-10);
        assertEquals(0, body.snapshot().angularVelocity().length(), 1.0e-10);
    }

    @Test
    void aSlantedHalfHasVolumeCentroidAndPhysicallySettlesAfterOffCenterImpulse() {
        var split = MeshBisector.split(cube(), Vec3.ZERO, new Vec3(1, 1, 0));
        var body = FragmentBody.create(split.positive(), new Vec3(0, 2, 0), Vec3.ZERO);
        assertEquals(.5, body.mass(), 1.0e-8);
        assertEquals(1.0 / 6, body.centerOfMassLocal().x, 1.0e-8);
        assertEquals(1.0 / 6, body.centerOfMassLocal().y, 1.0e-8);
        body.addImpulse(new Vec3(.12, .05, 0), new Vec3(0, 2, .1));
        assertTrue(body.snapshot().angularVelocity().length() > 0);
        for (int i = 0; i < 120; i++) body.step(.05, terrain(FLOOR));
        assertTrue(body.isSleeping(), () -> "Cut half did not settle: " + body.snapshot());
        // The conservative rotated AABB can extend below a slanted mesh's actual support face.
        assertTrue(body.snapshot().position().y > .05);
        assertTrue(body.snapshot().position().y < 1);
    }

    @Test
    void sweptSamplesStopFastMotionAtAThinSideWall() {
        var wall = new AABB(1, -100, -10, 1.04, 100, 10);
        var body = FragmentBody.create(cube(), Vec3.ZERO, new Vec3(32, 0, 0));
        int contacts = 0;
        for (int i = 0; i < 12; i++) {
            body.step(.05, terrain(wall));
            contacts += body.lastContactCount();
            assertTrue(body.bounds().maxX < 1.025, () -> "Tunneled through thin wall: " + body.bounds());
        }
        assertTrue(contacts > 0);
        assertTrue(body.snapshot().linearVelocity().x < 1);
    }

    @Test
    void raisedSlabChangesLandingHeightRatherThanClampingToTheSpawnPlane() {
        var slab = new AABB(-3, 0, -3, 3, .5, 3);
        var body = FragmentBody.create(cube(), new Vec3(0, 3, 0), Vec3.ZERO);
        for (int i = 0; i < 120; i++) body.step(.05, terrain(FLOOR, slab));
        assertTrue(body.isSleeping(), () -> "Slab contact did not settle: " + body.snapshot());
        assertEquals(1, body.snapshot().position().y, .03);
        assertTrue(body.bounds().minY >= .48);
    }

    @Test
    void surfaceFrictionRemovesSlidingEnergy() {
        var body = FragmentBody.create(cube(), new Vec3(0, .51, 0), new Vec3(3, 0, 0));
        for (int i = 0; i < 120; i++) body.step(.05, terrain(FLOOR));
        assertTrue(body.isSleeping(), () -> "Sliding body did not settle: " + body.snapshot());
        assertTrue(body.snapshot().position().x < 3, "Friction should stop the body before free sliding carries it far away");
    }

    @Test
    void impulsesWakeASettledBodyAndRenderInterpolationIsDetached() {
        var body = FragmentBody.create(cube(), new Vec3(0, .51, 0), Vec3.ZERO);
        for (int i = 0; i < 100; i++) body.step(.05, terrain(FLOOR));
        assertTrue(body.isSleeping());
        body.addImpulse(new Vec3(0, 2, 0), body.snapshot().position());
        assertFalse(body.isSleeping());
        var before = body.snapshot().position();
        body.step(.05, terrain(FLOOR));
        assertEquals(before, body.interpolated(0).position());
        assertEquals(body.snapshot().position(), body.interpolated(1).position());
        var rotation = body.snapshot().orientation();
        var frozenRotation = new Quaternionf(rotation);
        rotation.rotateX(1);
        assertEquals(frozenRotation, body.snapshot().orientation());
    }

    @Test
    void twoSlantedCompoundAnimalHalvesSettleAfterAOneAndAHalfBlockDrop() {
        var triangles = new ArrayList<CutTriangle>();
        addBox(triangles, 0, new Vec3(0, 1, 0), new Vec3(.9, .8, 1.4));
        addBox(triangles, 1, new Vec3(0, 1.2, -.85), new Vec3(.6, .6, .6));
        for (int i = 0; i < 4; i++) {
            addBox(triangles, 2 + i, new Vec3((i & 1) == 0 ? -.28 : .28, .4, (i & 2) == 0 ? -.45 : .45), new Vec3(.22, .8, .22));
        }
        var normal = new Vec3(1, .4, .2).normalize();
        var localPoint = new Vec3(0, .8, 0);
        var origin = new Vec3(0, 1.5, 0);
        var split = MeshBisector.split(new CutMesh(triangles), localPoint, normal);
        var positive = FragmentBody.create(split.positive(), origin, Vec3.ZERO);
        var negative = FragmentBody.create(split.negative(), origin, Vec3.ZERO);
        double reducedMass = positive.mass() * negative.mass() / (positive.mass() + negative.mass());
        var impulse = normal.scale(reducedMass * .65);
        positive.addImpulse(impulse, origin.add(localPoint));
        negative.addImpulse(impulse.scale(-1), origin.add(localPoint));
        for (int i = 0; i < 120; i++) {
            positive.step(.05, terrain(FLOOR));
            negative.step(.05, terrain(FLOOR));
        }
        assertTrue(positive.isSleeping(), () -> "Positive animal half did not settle: " + positive.snapshot());
        assertTrue(negative.isSleeping(), () -> "Negative animal half did not settle: " + negative.snapshot());
        assertTrue(positive.snapshot().position().y > 0);
        assertTrue(negative.snapshot().position().y > 0);
    }

    @Test
    void invalidInputsAndTerrainBudgetAreBounded() {
        assertThrows(IllegalArgumentException.class, () -> FragmentBody.create(CutMesh.EMPTY, Vec3.ZERO, Vec3.ZERO));
        assertThrows(IllegalArgumentException.class, () -> FragmentBody.create(cube(), Vec3.ZERO, new Vec3(Double.NaN, 0, 0)));
        var body = FragmentBody.create(cube(), new Vec3(0, 2, 0), Vec3.ZERO);
        assertThrows(IllegalArgumentException.class, () -> body.step(.5, EMPTY));
        body.step(.05, bounds -> Collections.nCopies(FragmentBody.MAX_COLLISION_BOXES + 1, FLOOR));
        assertTrue(body.isBudgetLimited());
        assertTrue(body.isSleeping());
        assertEquals(2, body.snapshot().position().y, 1.0e-10);
    }

    private static CollisionWorld terrain(AABB... boxes) {
        return bounds -> Arrays.stream(boxes).filter(box -> box.intersects(bounds)).toList();
    }

    private static void addBox(List<CutTriangle> output, int component, Vec3 center, Vec3 size) {
        for (var triangle : cube().triangles()) {
            var vertices = triangle.vertices().stream().map(vertex -> new CutVertex(
                    new Vec3(vertex.position().x * size.x, vertex.position().y * size.y, vertex.position().z * size.z).add(center),
                    vertex.u(), vertex.v(), vertex.normal(), vertex.color())).toList();
            output.add(new CutTriangle(0, component, vertices.get(0), vertices.get(1), vertices.get(2)));
        }
    }

    private static CutMesh cube() {
        var points = new Vec3[]{new Vec3(-.5, -.5, -.5), new Vec3(.5, -.5, -.5), new Vec3(.5, .5, -.5), new Vec3(-.5, .5, -.5),
                new Vec3(-.5, -.5, .5), new Vec3(.5, -.5, .5), new Vec3(.5, .5, .5), new Vec3(-.5, .5, .5)};
        int[][] faces = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 4, 7, 3}, {1, 2, 6, 5}, {0, 1, 5, 4}, {3, 7, 6, 2}};
        var triangles = new ArrayList<CutTriangle>();
        for (var face : faces) {
            var normal = points[face[1]].subtract(points[face[0]]).cross(points[face[2]].subtract(points[face[0]])).normalize();
            var vertices = new CutVertex[4];
            for (int i = 0; i < 4; i++) vertices[i] = new CutVertex(points[face[i]], 0, 0, normal, -1);
            triangles.add(new CutTriangle(0, 0, vertices[0], vertices[1], vertices[2]));
            triangles.add(new CutTriangle(0, 0, vertices[0], vertices[2], vertices[3]));
        }
        return new CutMesh(triangles);
    }
}
