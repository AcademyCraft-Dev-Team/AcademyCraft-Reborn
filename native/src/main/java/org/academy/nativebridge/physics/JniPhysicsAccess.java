package org.academy.nativebridge.physics;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;

final class JniPhysicsAccess implements PhysicsNativeAccess {
    private static @Nullable NativePhysicsArtifact loaded;

    private JniPhysicsAccess() {
    }

    static synchronized JniPhysicsAccess open(NativePhysicsArtifact artifact) throws IOException {
        var verified = NativePhysicsArtifact.verify(artifact.library(), artifact.manifest(), NativePhysicsArtifact.currentPlatform());
        if (!artifact.sha256().equals(verified.sha256()) || !artifact.platform().equals(verified.platform())) {
            throw new IOException("Native physics artifact changed after verification: " + artifact.library());
        }
        try {
            if (loaded == null) {
                loadVerified(verified);
                loaded = verified;
            } else if (!loaded.library().equals(verified.library()) || !loaded.sha256().equals(verified.sha256())) {
                throw new IOException("Native physics already loaded from " + loaded.library()
                        + "; refusing conflicting path or digest: " + verified.library());
            }
            int abi = nativeAbiVersion();
            int engine = nativeEngineVersion();
            if (abi != NativePhysicsArtifact.ABI || engine != NativePhysicsArtifact.ENGINE_VERSION) {
                throw new IOException("Incompatible native physics library: ABI " + abi + ", engine " + engine);
            }
            return new JniPhysicsAccess();
        } catch (LinkageError | IllegalCallerException | SecurityException failure) {
            throw new IOException("Cannot load JNI physics for " + verified.platform() + " from "
                    + verified.library() + ": " + failure.getMessage(), failure);
        }
    }

    private static void loadVerified(NativePhysicsArtifact artifact) throws IOException {
        if (artifact.isBundled()) {
            System.load(artifact.library().toString());
            return;
        }
        var directory = Files.createTempDirectory("academy-native-physics-");
        var copy = directory.resolve(artifact.library().getFileName());
        directory.toFile().deleteOnExit();
        copy.toFile().deleteOnExit();
        NativePhysicsArtifact.copyBounded(artifact.library(), copy);
        if (!artifact.sha256().equals(NativePhysicsArtifact.digest(copy))) {
            throw new IOException("Native physics artifact changed while preparing its private copy");
        }
        System.load(copy.toRealPath().toString());
    }

    private static void check(String operation, int status) {
        if (status != 0) throw new NativePhysicsException(operation, status);
    }

    private static native int nativeAbiVersion();

    private static native int nativeEngineVersion();

    private static native int nativeCreateWorld(double[] gravity, long[] out);

    private static native int nativeDestroyWorld(long world);

    private static native int nativeStep(long world, double duration, int substeps);

    private static native int nativeCreateBody(long world, int kind, double[] description, double[] boxes, long[] out);

    private static native int nativeState(long world, long body, double[] out);

    private static native int nativeSetPose(long world, long body, double[] pose);

    private static native int nativeSetVelocity(long world, long body, double[] velocity);

    private static native int nativeImpulse(long world, long body, double[] impulseAndPoint);

    private static native int nativeSleep(long world, long body);

    private static native int nativeWake(long world, long body);

    private static native int nativeSetSimulationPaused(long world, long body, boolean paused);

    private static native int nativeRemoveBody(long world, long body);

    private static native int nativeCreateFixedJoint(long world, long first, long second, double[] anchors);

    int abiVersion() {
        return nativeAbiVersion();
    }

    int engineVersion() {
        return nativeEngineVersion();
    }

    @Override
    public long createWorld(double[] gravity) {
        var handle = new long[1];
        check("world_create", nativeCreateWorld(gravity, handle));
        return handle[0];
    }

    @Override
    public void destroyWorld(long world) {
        check("world_destroy", nativeDestroyWorld(world));
    }

    @Override
    public void step(long world, double duration, int substeps) {
        check("world_step", nativeStep(world, duration, substeps));
    }

    @Override
    public long createBody(long world, int kind, double[] description, double[] boxes) {
        var handle = new long[1];
        check("body_create", nativeCreateBody(world, kind, description, boxes, handle));
        return handle[0];
    }

    @Override
    public double[] state(long world, long body) {
        var state = new double[26];
        check("body_state", nativeState(world, body, state));
        return state;
    }

    @Override
    public void setPose(long world, long body, double[] pose) {
        check("body_set_pose", nativeSetPose(world, body, pose));
    }

    @Override
    public void setVelocity(long world, long body, double[] velocity) {
        check("body_set_velocity", nativeSetVelocity(world, body, velocity));
    }

    @Override
    public void impulse(long world, long body, double[] impulseAndPoint) {
        check("body_impulse_at_point", nativeImpulse(world, body, impulseAndPoint));
    }

    @Override
    public void sleep(long world, long body) {
        check("body_sleep", nativeSleep(world, body));
    }

    @Override
    public void wake(long world, long body) {
        check("body_wake", nativeWake(world, body));
    }

    @Override
    public void setSimulationPaused(long world, long body, boolean paused) {
        check("body_set_simulation_paused", nativeSetSimulationPaused(world, body, paused));
    }

    @Override
    public void removeBody(long world, long body) {
        check("body_remove", nativeRemoveBody(world, body));
    }

    @Override
    public void createFixedJoint(long world, long body1, long body2, double[] anchors) {
        check("fixed_joint_create", nativeCreateFixedJoint(world, body1, body2, anchors));
    }
}
