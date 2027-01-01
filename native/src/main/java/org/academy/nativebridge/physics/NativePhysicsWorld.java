package org.academy.nativebridge.physics;

import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

public final class NativePhysicsWorld implements AutoCloseable {
    public static final int MAX_BODIES = 256;
    public static final int MAX_BOXES_PER_BODY = 256;
    public static final int MAX_BOXES = 32_768;
    private final NativePhysicsLibrary library;
    private final PhysicsNativeAccess access;
    private final PhysicsVector gravity;
    private final boolean onDemand;
    private final PhysicsVector origin;
    private final Set<NativePhysicsBody> bodies = new LinkedHashSet<>();
    private final @Nullable NativePhysicsTrace trace = NativePhysicsTrace.open();
    private long handle;
    private int boxes;
    private boolean failed;
    private boolean closed;

    NativePhysicsWorld(NativePhysicsLibrary library, PhysicsNativeAccess access, PhysicsVector gravity,
                       PhysicsVector origin, boolean onDemand) {
        this.library = library;
        this.access = access;
        this.origin = origin;
        this.gravity = gravity;
        this.onDemand = onDemand;
        try {
            if (trace != null) trace("WORLD", 0, gravity.array());
            if (!onDemand) allocate();
        } catch (RuntimeException | Error failure) {
            try {
                if (trace != null) trace.close();
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static PhysicsVector vector(double[] values, int offset) {
        return new PhysicsVector(values[offset], values[offset + 1], values[offset + 2]);
    }

    private static PhysicsQuaternion quaternion(double[] values, int offset) {
        return new PhysicsQuaternion(values[offset], values[offset + 1], values[offset + 2], values[offset + 3]);
    }

    private void trace(String operation, long body, double[] values) {
        if (trace == null) return;
        try {
            trace.write(operation, body, values);
        } catch (RuntimeException failure) {
            failed = true;
            throw failure;
        }
    }

    boolean isAllocated() {
        return handle != 0;
    }

    private void allocate() {
        library.requireWorldSlot();
        handle = access.createWorld(gravity.array());
        if (handle == 0) throw new IllegalStateException("Native physics returned a null world");
    }

    public PhysicsVector origin() {
        requireOpen();
        return origin;
    }

    public NativePhysicsBody createBody(BodyType type, PhysicsPose pose, List<PhysicsBox> cuboids,
                                        double density, double friction, double restitution, boolean ccd) {
        requireOpen();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(pose, "pose");
        Objects.requireNonNull(cuboids, "cuboids");
        int count = cuboids.size();
        if (count == 0 || count > MAX_BOXES_PER_BODY)
            throw new IllegalArgumentException("Native body requires 1 to 256 cuboids");
        if (bodies.size() >= MAX_BODIES || boxes + count > MAX_BOXES) {
            throw new IllegalStateException("Native physics world body/cuboid limit reached");
        }
        var shapes = List.copyOf(cuboids);
        PhysicsLimits.range(density, 0, 1.0E9, "density");
        if (type == BodyType.DYNAMIC && density == 0)
            throw new IllegalArgumentException("Dynamic bodies require positive density");
        PhysicsLimits.range(friction, 0, 10, "friction");
        PhysicsLimits.range(restitution, 0, 1, "restitution");
        var description = new double[21];
        System.arraycopy(relativePose(pose), 0, description, 0, 7);
        description[13] = density;
        description[14] = friction;
        description[15] = restitution;
        description[18] = 1;
        description[19] = ccd ? 1 : 0;
        description[20] = 1;
        var data = new double[count * 10];
        for (int index = 0; index < shapes.size(); index++) {
            var shape = shapes.get(index);
            int offset = index * 10;
            var center = shape.center();
            var rotation = shape.rotation();
            var extent = shape.halfExtents();
            data[offset] = center.x();
            data[offset + 1] = center.y();
            data[offset + 2] = center.z();
            data[offset + 3] = rotation.x();
            data[offset + 4] = rotation.y();
            data[offset + 5] = rotation.z();
            data[offset + 6] = rotation.w();
            data[offset + 7] = extent.x();
            data[offset + 8] = extent.y();
            data[offset + 9] = extent.z();
        }
        if (!isAllocated()) allocate();
        long bodyHandle;
        try {
            bodyHandle = call(() -> access.createBody(handle, type.code, description, data));
            if (bodyHandle == 0) {
                failed = true;
                throw new IllegalStateException("Native physics returned a null body");
            }
        } catch (RuntimeException | Error failure) {
            try {
                releaseIfIdle();
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        if (trace != null) {
            var payload = new double[1 + description.length + data.length];
            payload[0] = type.code;
            System.arraycopy(description, 0, payload, 1, description.length);
            System.arraycopy(data, 0, payload, 1 + description.length, data.length);
            trace("CREATE", bodyHandle, payload);
        }
        var body = new NativePhysicsBody(this, bodyHandle, type, count, ccd);
        bodies.add(body);
        boxes += count;
        return body;
    }

    public void createFixedJoint(NativePhysicsBody first, NativePhysicsBody second,
                                 PhysicsVector firstAnchor, PhysicsVector secondAnchor) {
        requireOpen();
        requireSimulatingDynamic(first);
        requireSimulatingDynamic(second);
        if (first == second) throw new IllegalArgumentException("A fixed joint requires two distinct bodies");
        PhysicsLimits.vector(Objects.requireNonNull(firstAnchor, "firstAnchor"), 1.0E6, "first joint anchor");
        PhysicsLimits.vector(Objects.requireNonNull(secondAnchor, "secondAnchor"), 1.0E6, "second joint anchor");
        run(() -> access.createFixedJoint(handle, first.handle, second.handle, new double[]{
                firstAnchor.x(), firstAnchor.y(), firstAnchor.z(),
                secondAnchor.x(), secondAnchor.y(), secondAnchor.z()}));
        if (trace != null)
            trace("JOINT", first.handle, new double[]{second.handle, firstAnchor.x(), firstAnchor.y(), firstAnchor.z(), secondAnchor.x(), secondAnchor.y(), secondAnchor.z()});
    }

    public void step(double duration, int substeps) {
        requireOpen();
        if (!Double.isFinite(duration) || duration <= 0 || duration > 0.1 || substeps < 1 || substeps > 16
                || duration / substeps < 1.0E-6) {
            throw new IllegalArgumentException("Physics step requires dt in (0, 0.1], 1..16 substeps and substep >= 1e-6 seconds");
        }
        if (!isAllocated()) return;
        run(() -> access.step(handle, duration, substeps));
        if (trace != null) trace("STEP", 0, new double[]{duration, substeps});
    }

    PhysicsBodyState state(NativePhysicsBody body) {
        requireBody(body);
        return call(() -> {
            var data = access.state(handle, body.handle);
            trace("STATE", body.handle, data);
            if (data.length != 26 || data[25] != body.type.code || data[24] != 0 && data[24] != 1) {
                throw new IllegalStateException("Malformed native physics state");
            }
            for (double value : data)
                if (!Double.isFinite(value)) throw new IllegalStateException("Non-finite native physics state");
            return new PhysicsBodyState(new PhysicsPose(vector(data, 0).add(origin), quaternion(data, 3)),
                    vector(data, 7), vector(data, 10), data[13], vector(data, 14), vector(data, 17),
                    quaternion(data, 20), data[24] == 1, body.type);
        });
    }

    void setPose(NativePhysicsBody body, PhysicsPose pose) {
        requireBody(body);
        var values = relativePose(Objects.requireNonNull(pose, "pose"));
        run(() -> access.setPose(handle, body.handle, values));
        trace("POSE", body.handle, values);
    }

    public void setVelocity(NativePhysicsBody body, PhysicsVector linear, PhysicsVector angular) {
        requireSimulatingDynamic(body);
        PhysicsLimits.vector(Objects.requireNonNull(linear, "linear"), 1.0E4, "linear velocity");
        PhysicsLimits.vector(Objects.requireNonNull(angular, "angular"), 1.0E4, "angular velocity");
        run(() -> access.setVelocity(handle, body.handle,
                new double[]{linear.x(), linear.y(), linear.z(), angular.x(), angular.y(), angular.z()}));
        if (trace != null)
            trace("VELOCITY", body.handle, new double[]{linear.x(), linear.y(), linear.z(), angular.x(), angular.y(), angular.z()});
    }

    public void impulse(NativePhysicsBody body, PhysicsVector impulse, PhysicsVector worldPoint) {
        requireSimulatingDynamic(body);
        PhysicsLimits.vector(Objects.requireNonNull(impulse, "impulse"), 1.0E12, "impulse");
        var point = Objects.requireNonNull(worldPoint, "worldPoint").subtract(origin);
        PhysicsLimits.vector(point, 1.0E6, "relative impulse point");
        run(() -> access.impulse(handle, body.handle,
                new double[]{impulse.x(), impulse.y(), impulse.z(), point.x(), point.y(), point.z()}));
        if (trace != null)
            trace("IMPULSE", body.handle, new double[]{impulse.x(), impulse.y(), impulse.z(), point.x(), point.y(), point.z()});
    }

    void sleep(NativePhysicsBody body) {
        requireSimulatingDynamic(body);
        run(() -> access.sleep(handle, body.handle));
        if (trace != null) trace("SLEEP", body.handle, new double[0]);
    }

    void wake(NativePhysicsBody body) {
        requireSimulatingDynamic(body);
        run(() -> access.wake(handle, body.handle));
        if (trace != null) trace("WAKE", body.handle, new double[0]);
    }

    void setSimulationPaused(NativePhysicsBody body, boolean paused) {
        requireDynamic(body);
        if (body.simulationPaused == paused) return;
        run(() -> access.setSimulationPaused(handle, body.handle, paused));
        body.simulationPaused = paused;
        if (trace != null) trace("PAUSE", body.handle, new double[]{paused ? 1 : 0});
    }

    void remove(NativePhysicsBody body) {
        library.requireThread();
        if (body.removed) return;
        requireBody(body);
        run(() -> access.removeBody(handle, body.handle));
        if (trace != null) trace("REMOVE", body.handle, new double[0]);
        body.removed = true;
        bodies.remove(body);
        boxes -= body.boxCount;
        releaseIfIdle();
    }

    private void releaseIfIdle() {
        if (onDemand && bodies.isEmpty()) releaseWorld();
    }

    void requireBody(NativePhysicsBody body) {
        requireOpen();
        if (body.removed || !bodies.contains(body))
            throw new IllegalStateException("Native physics body is no longer alive");
    }

    private void requireDynamic(NativePhysicsBody body) {
        requireBody(body);
        if (body.type != BodyType.DYNAMIC) throw new IllegalArgumentException("Operation requires a dynamic body");
    }

    private void requireSimulatingDynamic(NativePhysicsBody body) {
        requireDynamic(body);
        if (body.simulationPaused) throw new IllegalStateException("Native physics body simulation is paused");
    }

    private double[] relativePose(PhysicsPose pose) {
        PhysicsLimits.vector(pose.position().subtract(origin), 1.0E6, "relative body position");
        return pose.relativeArray(origin);
    }

    private void requireOpen() {
        library.requireOpen();
        if (closed) throw new IllegalStateException("Native physics world is closed");
        if (failed) throw new IllegalStateException("Native physics world failed; close it instead of retrying");
    }

    private <T> T call(Supplier<T> action) {
        try {
            return action.get();
        } catch (RuntimeException | Error failure) {
            if (!(failure instanceof NativePhysicsException nativeFailure)
                    || nativeFailure.status() != 1 && nativeFailure.status() != 3) failed = true;
            throw failure;
        }
    }

    private void run(Runnable action) {
        call(() -> {
            action.run();
            return true;
        });
    }

    private void releaseWorld() {
        if (!isAllocated()) return;
        try {
            access.destroyWorld(handle);
            handle = 0;
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        }
    }

    @Override
    public void close() {
        library.requireThread();
        if (closed) return;
        releaseWorld();
        closed = true;
        for (var body : bodies) body.removed = true;
        bodies.clear();
        boxes = 0;
        library.removed(this);
        if (trace != null) trace.close();
    }
}
