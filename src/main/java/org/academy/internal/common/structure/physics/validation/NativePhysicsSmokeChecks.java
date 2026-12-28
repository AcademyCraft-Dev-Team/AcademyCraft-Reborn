package org.academy.internal.common.structure.physics.validation;

import org.academy.internal.common.structure.physics.NativePhysicsRuntime;
import org.academy.nativebridge.physics.BodyType;
import org.academy.nativebridge.physics.NativePhysicsLibrary;
import org.academy.nativebridge.physics.PhysicsBox;
import org.academy.nativebridge.physics.PhysicsPose;
import org.academy.nativebridge.physics.PhysicsQuaternion;
import org.academy.nativebridge.physics.PhysicsVector;

import java.io.IOException;
import java.util.List;

/** Small real solver check shared by the opt-in mod loading probes; never touches a game world. */
final class NativePhysicsSmokeChecks {
    private NativePhysicsSmokeChecks() {}

    static String run() throws IOException {
        var ownerModule = NativePhysicsSmokeChecks.class.getModule();
        require(ownerModule.isNamed() && "academy".equals(ownerModule.getName()),
                "Mod loading probe must execute its owner in the academy game module");
        String bindingModule;
        boolean bindingNativeAccess;
        double height;
        double velocity;
        try (var library = NativePhysicsRuntime.openConfigured();
             var world = library.createWorld(PhysicsVector.ZERO, new PhysicsVector(0, -9.81, 0))) {
            bindingModule = library.bindingModuleName();
            bindingNativeAccess = library.bindingNativeAccessEnabled();
            var nativeModule = NativePhysicsLibrary.class.getModule();
            require(bindingModule.equals(nativeModule.isNamed() ? nativeModule.getName() : "ALL-UNNAMED")
                            || "ALL-UNNAMED".equals(bindingModule) && bindingNativeAccess,
                    "Unexpected native physics binding module");
            var floor = world.createBody(BodyType.FIXED, poseAtHeight(-0.5), unitHeightBox(8, 8), 1, 0.6, 0, false);
            var falling = world.createBody(BodyType.DYNAMIC, poseAtHeight(4), unitHeightBox(0.5, 0.5), 1, 0.6, 0, true);
            for (int step = 0; step < 60; step++) world.step(1.0 / 120.0, 1);
            double intermediate = falling.pose().position().y();
            require(intermediate > 2 && intermediate < 3.1 && falling.linearVelocity().y() < -4,
                    "Real solver did not apply gravity");
            for (int step = 0; step < 660; step++) world.step(1.0 / 120.0, 1);
            height = falling.pose().position().y();
            velocity = falling.linearVelocity().y();
            require(Double.isFinite(height) && Math.abs(height - 0.5) < 0.05 && Math.abs(velocity) < 0.05,
                    "Real solver failed its static floor contact");
            require(floor.pose().position().y() == -0.5, "Fixed floor moved");
            require(falling.isCcdEnabled(), "CCD creation flag was lost");
        }
        return "owner_module=" + ownerModule.getName()
                + "\nbinding_module=" + bindingModule + "\nbinding_native_access=" + bindingNativeAccess
                + "\nsteps=720\nheight=" + height + "\nvertical_velocity=" + velocity
                + "\nclosed=true\n";
    }

    private static PhysicsPose poseAtHeight(double y) {
        return new PhysicsPose(new PhysicsVector(0.0, y, 0.0), PhysicsQuaternion.IDENTITY);
    }

    private static List<PhysicsBox> unitHeightBox(double x, double z) {
        return List.of(new PhysicsBox(PhysicsVector.ZERO, PhysicsQuaternion.IDENTITY, new PhysicsVector(x, 0.5, z)));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
