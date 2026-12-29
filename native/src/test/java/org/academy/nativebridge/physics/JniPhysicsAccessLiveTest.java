package org.academy.nativebridge.physics;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@ResourceLock("systemProperties")
class JniPhysicsAccessLiveTest {
    private static final List<PhysicsBox> BOX = List.of(new PhysicsBox(PhysicsVector.ZERO,
            PhysicsQuaternion.IDENTITY, new PhysicsVector(0.5, 0.5, 0.5)));

    @BeforeAll
    static void requireBundle() throws IOException {
        var platform = NativePhysicsArtifact.currentPlatform();
        var artifact = NativePhysicsArtifact.bundled();
        if (platform.equals("windows-x86_64")) assertNotNull(artifact);
        assumeTrue(artifact != null, "No bundled native physics library for " + platform);
    }

    @Test
    void verifiesEnvelopeVersionsAndCanonicalLoadIdentity(@TempDir Path directory) throws IOException {
        var artifact = Objects.requireNonNull(NativePhysicsArtifact.bundled());
        var resource = NativePhysicsArtifact.BUNDLED_DIRECTORY + artifact.platform() + "/" + artifact.library().getFileName() + ".b64";
        try (var input = getClass().getResourceAsStream(resource)) {
            assertNotNull(input);
            assertArrayEquals(Base64.getMimeDecoder().decode(input.readAllBytes()), Files.readAllBytes(artifact.library()));
        }
        assertEquals(artifact.sha256(), NativePhysicsArtifact.digest(artifact.library()));
        try (var access = JniPhysicsAccess.open(artifact)) {
            assertEquals(2, access.abiVersion());
            assertEquals(3601, access.engineVersion());
        }
        var alias = artifact.library().getParent().resolve(".").resolve(artifact.library().getFileName());
        var same = new NativePhysicsArtifact(alias, artifact.manifest(), artifact.sha256(), artifact.platform());
        try (var access = JniPhysicsAccess.open(same)) {
            assertEquals(2, access.abiVersion());
        }
        var invalid = new NativePhysicsArtifact(alias, artifact.manifest(), "0".repeat(64), artifact.platform());
        assertThrows(IOException.class, () -> openUnexpectedArtifact(invalid));
        var copy = Files.copy(artifact.library(), directory.resolve(artifact.library().getFileName()));
        var other = NativePhysicsArtifact.verify(copy, artifact.manifest(), artifact.platform());
        var conflict = assertThrows(IOException.class, () -> openUnexpectedArtifact(other));
        assertTrue(conflict.getMessage().contains("conflicting"));
    }

    private static void openUnexpectedArtifact(NativePhysicsArtifact artifact) throws IOException {
        try (var ignored = JniPhysicsAccess.open(artifact)) {
            fail("Unexpectedly opened native physics artifact");
        }
    }

    @Test
    void rejectsInvalidBuffersAndStaleHandlesWithoutLosingTheWorld() throws IOException {
        try (var access = JniPhysicsAccess.open(Objects.requireNonNull(NativePhysicsArtifact.bundled()))) {
            assertEquals(4, assertThrows(NativePhysicsException.class, () -> access.createWorld(new double[2])).status());
            var world = access.createWorld(new double[3]);
            try {
                assertEquals(4, assertThrows(NativePhysicsException.class,
                        () -> access.createBody(world, 1, new double[21], new double[11])).status());
                assertEquals(3, assertThrows(NativePhysicsException.class,
                        () -> access.createBody(world, 1, new double[21], new double[2570])).status());
                assertEquals(1, assertThrows(NativePhysicsException.class, () -> access.step(world, Double.NaN, 1)).status());
                assertEquals(2, assertThrows(NativePhysicsException.class, () -> access.state(world, 0)).status());
                access.step(world, 0.01, 1);
            } finally {
                access.destroyWorld(world);
            }
            assertEquals(2, assertThrows(NativePhysicsException.class, () -> access.destroyWorld(world)).status());
        }
    }

    @Test
    void idleDimensionsShareWorldCapacityAndCanReactivateAfterExhaustion() throws IOException {
        var origin = PhysicsVector.ZERO;
        var gravity = new PhysicsVector(0, -9.81, 0);
        try (var library = NativePhysicsLibrary.openConfigured();
             var otherHost = NativePhysicsLibrary.openConfigured()) {
            var dimensions = new ArrayList<NativePhysicsWorld>();
            for (int index = 0; index < 26; index++) {
                var world = library.createOnDemandWorld(origin, gravity);
                world.step(0.05, 3);
                assertFalse(world.isAllocated());
                dimensions.add(world);
            }
            var bodies = new ArrayList<NativePhysicsBody>();
            for (int index = 0; index < NativePhysicsLibrary.MAX_WORLDS; index++) {
                bodies.add(create(dimensions.get(index), BodyType.DYNAMIC, origin));
            }
            var overflow = otherHost.createOnDemandWorld(origin, gravity);
            try (var terrain = create(dimensions.getFirst(), BodyType.FIXED, origin)) {
                bodies.getFirst().close();
                assertTrue(dimensions.getFirst().isAllocated());
                assertEquals(3, assertThrows(NativePhysicsException.class,
                        () -> create(overflow, BodyType.DYNAMIC, origin)).status());
                assertEquals(0, terrain.mass());
            }
            assertFalse(dimensions.getFirst().isAllocated());
            try (var body = create(overflow, BodyType.DYNAMIC, origin)) {
                assertTrue(body.mass() > 0);
            }
            for (int index = NativePhysicsLibrary.MAX_WORLDS; index < dimensions.size(); index++) {
                var world = dimensions.get(index);
                try (var body = create(world, BodyType.DYNAMIC, origin)) {
                    world.step(0.05, 3);
                    assertTrue(body.linearVelocity().y() < 0);
                }
                assertFalse(world.isAllocated());
            }
            create(dimensions.getFirst(), BodyType.DYNAMIC, origin);
            assertThrows(IllegalStateException.class, bodies.getFirst()::state);
            assertTrue(bodies.getLast().mass() > 0);
        }
    }

    @Test
    void simulatesGravityImpulsePauseSleepAndJointWithRealRapier() throws IOException {
        var origin = new PhysicsVector(29_999_000, 100, -29_999_000);
        var gravity = new PhysicsVector(0, -9.81, 0);
        NativePhysicsBody falling;
        try (var library = NativePhysicsLibrary.openConfigured();
             var world = library.createWorld(origin, gravity)) {
            var floor = create(world, BodyType.FIXED, origin);
            var start = origin.add(new PhysicsVector(0.125, 10, 0));
            falling = create(world, BodyType.DYNAMIC, start);
            assertEquals(0, floor.mass());
            assertEquals(1, falling.mass(), 1e-12);
            assertEquals(start, falling.pose().position());
            falling.applyImpulse(new PhysicsVector(2, 0, 0), start);
            assertEquals(2, falling.linearVelocity().x(), 1e-12);
            for (int i = 0; i < 10; i++) world.step(0.05, 10);
            assertEquals(start.x() + 1, falling.pose().position().x(), 1e-8);
            assertEquals(start.y() - 9.81 * 0.125, falling.pose().position().y(), 0.015);
            assertEquals(-4.905, falling.linearVelocity().y(), 1e-9);
            assertEquals(origin, floor.pose().position());

            var before = falling.state();
            falling.setSimulationPaused(true);
            world.step(0.1, 4);
            assertTrue(falling.isSimulationPaused());
            assertEquals(before, falling.state());
            falling.setSimulationPaused(false);
            assertEquals(before.linearVelocity(), falling.linearVelocity());
            falling.sleep();
            assertTrue(falling.isSleeping());
            world.step(0.05, 2);
            assertEquals(before.pose(), falling.pose());
            falling.wake();
            assertFalse(falling.isSleeping());
            falling.setPose(new PhysicsPose(start, PhysicsQuaternion.IDENTITY));
            falling.setVelocity(new PhysicsVector(1, 0, 0), PhysicsVector.ZERO);
            assertEquals(1, falling.linearVelocity().x(), 1e-12);

            var second = create(world, BodyType.DYNAMIC, start.add(new PhysicsVector(2, 0, 0)));
            world.createFixedJoint(falling, second, new PhysicsVector(1, 0, 0), new PhysicsVector(-1, 0, 0));
            falling.applyImpulse(new PhysicsVector(3, 0, 0), start);
            for (int i = 0; i < 5; i++) world.step(0.05, 8);
            assertEquals(2, second.pose().position().x() - falling.pose().position().x(), 1e-5);
            assertEquals(2, second.linearVelocity().x(), 1e-5);
            second.close();
            assertThrows(IllegalStateException.class, second::state);
            world.step(0.05, 2);
        }
        assertThrows(IllegalStateException.class, falling::state);
        try (var reopened = NativePhysicsLibrary.openConfigured()) {
            for (int i = 0; i < NativePhysicsLibrary.MAX_WORLDS; i++) reopened.createWorld(origin, gravity);
        }
    }

    private static NativePhysicsBody create(NativePhysicsWorld world, BodyType type, PhysicsVector position) {
        return world.createBody(type, new PhysicsPose(position, PhysicsQuaternion.IDENTITY), BOX, 1, 0.5, 0, true);
    }
}
