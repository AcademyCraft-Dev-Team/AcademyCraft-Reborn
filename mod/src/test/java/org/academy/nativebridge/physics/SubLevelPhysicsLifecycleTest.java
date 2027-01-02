package org.academy.nativebridge.physics;

import org.academy.internal.common.sublevel.SubLevelId;
import org.academy.internal.common.sublevel.SubLevelPhysicsUniverse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class SubLevelPhysicsLifecycleTest {
    private static final List<PhysicsBox> BOX = List.of(new PhysicsBox(PhysicsVector.ZERO,
            PhysicsQuaternion.IDENTITY, new PhysicsVector(0.5, 0.5, 0.5)));

    @Test
    void invalidInertiaDoesNotLeaveAnUninitializedSubLevel() {
        var access = new FakePhysicsAccess();
        try (var library = new NativePhysicsLibrary(access, () -> {
        })) {
            var world = library.createWorld(PhysicsVector.ZERO, PhysicsVector.ZERO);
            var universe = new SubLevelPhysicsUniverse(world);
            var id = SubLevelId.random();
            var pose = new PhysicsPose(PhysicsVector.ZERO, PhysicsQuaternion.IDENTITY);

            assertThrows(IllegalStateException.class, () -> universe.add(id, pose, BOX));
            assertFalse(universe.contains(id));
            assertTrue(universe.motion(id).isEmpty());
            assertTrue(access.states.isEmpty());
        }
    }
}
