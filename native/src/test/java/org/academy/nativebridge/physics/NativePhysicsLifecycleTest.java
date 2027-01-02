package org.academy.nativebridge.physics;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class NativePhysicsLifecycleTest {
    private static final List<PhysicsBox> BOX = List.of(new PhysicsBox(PhysicsVector.ZERO,
            PhysicsQuaternion.IDENTITY, new PhysicsVector(0.5, 0.5, 0.5)));

    private static NativePhysicsBody body(NativePhysicsWorld world) {
        return world.createBody(BodyType.DYNAMIC, PhysicsPose.IDENTITY, BOX, 1, 0.5, 0, false);
    }

    @Test
    void convertsFarOriginPositionsAndImpulsePointsWithoutFloatRounding() {
        var access = new FakePhysicsAccess();
        try (var library = new NativePhysicsLibrary(access, () -> {
        })) {
            var origin = new PhysicsVector(29_999_000, 100, -29_999_000);
            var world = library.createWorld(origin, PhysicsVector.ZERO);
            var position = origin.add(new PhysicsVector(0.125, 2, -0.25));
            var body = world.createBody(BodyType.DYNAMIC, new PhysicsPose(position, PhysicsQuaternion.IDENTITY), BOX, 1, 0.5, 0, true);
            assertArrayEquals(new double[]{0.125, 2, -0.25}, Arrays.copyOf(access.description, 3));
            assertEquals(position, body.pose().position());
            body.applyImpulse(new PhysicsVector(3, 0, 0), origin.add(new PhysicsVector(0.5, 1, 0)));
            assertArrayEquals(new double[]{3, 0, 0, 0.5, 1, 0}, access.impulse);
        }
    }

    @Test
    void pauseRejectsMotionCommandsWithoutFailingWorldAndRemainsIdempotent() {
        var access = new FakePhysicsAccess();
        try (var library = new NativePhysicsLibrary(access, () -> {
        })) {
            var world = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
            var body = body(world);
            body.setSimulationPaused(true);
            body.setSimulationPaused(true);
            assertTrue(body.isSimulationPaused());
            assertThrows(IllegalStateException.class, () -> body.setVelocity(PhysicsVector.ZERO, PhysicsVector.ZERO));
            assertThrows(IllegalStateException.class, () -> body.applyImpulse(PhysicsVector.ZERO, PhysicsVector.ZERO));
            assertThrows(IllegalStateException.class, body::sleep);
            assertThrows(IllegalStateException.class, body::wake);
            assertDoesNotThrow(() -> world.step(0.05, 3));
            assertDoesNotThrow(() -> body.setPose(new PhysicsPose(PhysicsVector.ZERO, PhysicsQuaternion.IDENTITY)));
            body.setSimulationPaused(false);
            body.setSimulationPaused(false);
            assertFalse(body.isSimulationPaused());
            assertEquals(List.of("pause:2:true", "pause:2:false"), access.events);
            body.setSimulationPaused(true);
            body.close();
            assertDoesNotThrow(body::close);
            assertThrows(IllegalStateException.class, () -> body.setSimulationPaused(false));
        }
    }

    @Test
    void destroysWorldsInReverseOrderBeforeReleasingCodeAndInvalidatesBodies() {
        var access = new FakePhysicsAccess();
        var library = new NativePhysicsLibrary(access, () -> access.events.add("release"));
        var first = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
        var body = body(first);
        var second = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
        library.close();
        assertEquals(List.of("destroy:3", "destroy:1", "close-access", "release"), access.events);
        assertThrows(IllegalStateException.class, body::state);
        assertThrows(IllegalStateException.class, () -> second.step(0.05, 3));
        assertThrows(IllegalStateException.class, () -> library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO));
        assertDoesNotThrow(body::close);
        assertDoesNotThrow(first::close);
        assertDoesNotThrow(library::close);
        assertEquals(4, access.events.size());
    }

    @Test
    void destroyFailureRetainsWorldAndAllowsOnlyCloseRetry() {
        var access = new FakePhysicsAccess();
        var library = new NativePhysicsLibrary(access, () -> access.events.add("release"));
        var world = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
        var body = body(world);
        access.destroyFails = true;
        assertThrows(NativePhysicsException.class, library::close);
        assertFalse(access.events.contains("release"));
        assertThrows(IllegalStateException.class, body::state);
        assertThrows(IllegalStateException.class, () -> library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO));
        access.destroyFails = false;
        library.close();
        assertEquals(List.of("destroy:1", "close-access", "release"), access.events);
    }

    @Test
    void accessCloseFailureCanBeRetried() {
        var access = new FakePhysicsAccess();
        var library = new NativePhysicsLibrary(access, () -> access.events.add("release"));
        library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
        access.closeFails = true;
        assertThrows(IllegalStateException.class, library::close);
        assertEquals(List.of("destroy:1"), access.events);
        assertThrows(IllegalStateException.class, () -> library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO));
        access.closeFails = false;
        library.close();
        assertEquals(List.of("destroy:1", "close-access", "release"), access.events);
    }

    @Test
    void nativePanicPoisonsOnlyThatWorldButItCanStillBeDestroyed() {
        var access = new FakePhysicsAccess();
        try (var library = new NativePhysicsLibrary(access, () -> {
        })) {
            var world = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
            var body = body(world);
            access.stepFails = true;
            assertThrows(NativePhysicsException.class, () -> world.step(0.05, 3));
            access.stepFails = false;
            assertThrows(IllegalStateException.class, () -> world.step(0.05, 3));
            assertThrows(IllegalStateException.class, body::state);
            assertDoesNotThrow(world::close);
            assertDoesNotThrow(() -> library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO).step(0.05, 3));
        }
    }

    @Test
    void rejectedCapacityAndArgumentsDoNotPoisonWorld() {
        var access = new FakePhysicsAccess();
        try (var library = new NativePhysicsLibrary(access, () -> {
        })) {
            var world = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
            for (int i = 0; i < NativePhysicsWorld.MAX_BODIES; i++) body(world);
            assertThrows(IllegalStateException.class, () -> body(world));
            assertThrows(IllegalArgumentException.class, () -> world.step(Double.NaN, 1));
            assertThrows(IllegalArgumentException.class, () -> world.step(0.05, 0));
            assertThrows(IllegalArgumentException.class, () -> world.step(1.0E-6, 16));
            assertDoesNotThrow(() -> world.step(0.05, 3));
            assertEquals(NativePhysicsWorld.MAX_BODIES, access.states.size());
        }
    }

    @Test
    void removedBodyCannotReachReusedWorldButCapacityIsReleased() {
        var access = new FakePhysicsAccess();
        try (var library = new NativePhysicsLibrary(access, () -> {
        })) {
            var world = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
            var old = body(world);
            old.close();
            var replacement = body(world);
            assertThrows(IllegalStateException.class, () -> old.setPose(PhysicsPose.IDENTITY));
            assertDoesNotThrow(old::close);
            assertDoesNotThrow(replacement::state);
            assertEquals(1, access.states.size());
        }
    }

    @Test
    void wrongThreadCannotQueryOrCloseNativeObjects() throws InterruptedException {
        var access = new FakePhysicsAccess();
        try (var library = new NativePhysicsLibrary(access, () -> {
        })) {
            var world = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
            var body = body(world);
            var error = new AtomicReference<@Nullable Throwable>();
            var thread = new Thread(() -> {
                try {
                    assertThrows(IllegalStateException.class, body::state);
                    assertThrows(IllegalStateException.class, world::close);
                    assertThrows(IllegalStateException.class, library::close);
                } catch (Throwable failure) {
                    error.set(failure);
                }
            });
            thread.start();
            thread.join();
            assertNull(error.get());
            assertTrue(access.events.isEmpty());
        }
    }

    @Test
    @ResourceLock("systemProperties")
    void traceSetupFailureDoesNotAllocateNativeWorld(@TempDir Path directory) {
        var key = "academy.nativePhysics.trace";
        var previous = System.setProperty(key, directory.resolve("missing/trace").toString());
        var access = new FakePhysicsAccess();
        try (var library = new NativePhysicsLibrary(access, () -> {
        })) {
            assertThrows(IllegalStateException.class, () -> library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO));
            assertEquals(1, access.next);
        } finally {
            if (previous == null) System.clearProperty(key);
            else System.setProperty(key, previous);
        }
    }
}
