package org.academy.nativebridge.physics;

public interface PhysicsNativeAccess extends AutoCloseable {
    long createWorld(double[] gravity);

    void destroyWorld(long world);

    void step(long world, double duration, int substeps);

    long createBody(long world, int kind, double[] description, double[] boxes);

    double[] state(long world, long body);

    void setPose(long world, long body, double[] pose);

    void setVelocity(long world, long body, double[] velocity);

    void impulse(long world, long body, double[] impulseAndPoint);

    void sleep(long world, long body);

    void wake(long world, long body);

    void setSimulationPaused(long world, long body, boolean paused);

    void removeBody(long world, long body);

    void createFixedJoint(long world, long body1, long body2, double[] anchors);

    @Override
    default void close() {
    }
}
