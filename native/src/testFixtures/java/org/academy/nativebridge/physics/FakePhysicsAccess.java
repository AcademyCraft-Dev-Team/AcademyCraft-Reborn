package org.academy.nativebridge.physics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class FakePhysicsAccess implements PhysicsNativeAccess {
    final List<String> events = new ArrayList<>();
    final Map<Long, double[]> states = new HashMap<>();
    long next = 1;
    double[] description = new double[0];
    double[] impulse = new double[0];
    boolean destroyFails;
    boolean stepFails;
    boolean closeFails;

    @Override
    public void close() {
        if (closeFails) throw new IllegalStateException("synthetic access close failure");
        events.add("close-access");
    }

    @Override
    public long createWorld(double[] gravity) {
        return next++;
    }

    @Override
    public void destroyWorld(long world) {
        if (destroyFails) throw new NativePhysicsException("world_destroy", 5);
        events.add("destroy:" + world);
    }

    @Override
    public void step(long world, double duration, int substeps) {
        if (stepFails) throw new NativePhysicsException("world_step", 6);
    }

    @Override
    public long createBody(long world, int kind, double[] description, double[] boxes) {
        this.description = description.clone();
        long id = next++;
        var state = new double[26];
        System.arraycopy(description, 0, state, 0, 13);
        state[13] = 1;
        state[23] = 1;
        state[25] = kind;
        states.put(id, state);
        return id;
    }

    @Override
    public double[] state(long world, long body) {
        return states.get(body).clone();
    }

    @Override
    public void setPose(long world, long body, double[] pose) {
        System.arraycopy(pose, 0, states.get(body), 0, 7);
    }

    @Override
    public void setVelocity(long world, long body, double[] velocity) {
        System.arraycopy(velocity, 0, states.get(body), 7, 6);
    }

    @Override
    public void impulse(long world, long body, double[] impulseAndPoint) {
        impulse = impulseAndPoint.clone();
    }

    @Override
    public void sleep(long world, long body) {
        states.get(body)[24] = 1;
    }

    @Override
    public void wake(long world, long body) {
        states.get(body)[24] = 0;
    }

    @Override
    public void setSimulationPaused(long world, long body, boolean paused) {
        events.add("pause:" + body + ":" + paused);
    }

    @Override
    public void removeBody(long world, long body) {
        states.remove(body);
    }

    @Override
    public void createFixedJoint(long world, long body1, long body2, double[] anchors) {
        events.add("joint:" + body1 + ":" + body2);
    }
}
