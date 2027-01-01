package org.academy.nativebridge.physics;

public final class NativePhysicsBody implements AutoCloseable {
    final long handle;
    final BodyType type;
    final int boxCount;
    private final NativePhysicsWorld world;
    private final boolean ccd;
    boolean removed;
    boolean simulationPaused;

    NativePhysicsBody(NativePhysicsWorld world, long handle, BodyType type, int boxCount, boolean ccd) {
        this.world = world;
        this.handle = handle;
        this.type = type;
        this.boxCount = boxCount;
        this.ccd = ccd;
    }

    public PhysicsBodyState state() {
        return world.state(this);
    }

    public PhysicsPose pose() {
        return state().pose();
    }

    public PhysicsVector linearVelocity() {
        return state().linearVelocity();
    }

    public PhysicsVector angularVelocity() {
        return state().angularVelocity();
    }

    public double mass() {
        return state().mass();
    }

    public PhysicsVector localCenterOfMass() {
        return state().localCenterOfMass();
    }

    public PhysicsVector principalInertia() {
        return state().principalInertia();
    }

    public boolean isSleeping() {
        return state().sleeping();
    }

    public boolean isCcdEnabled() {
        world.requireBody(this);
        return ccd;
    }

    public void setPose(PhysicsPose pose) {
        world.setPose(this, pose);
    }

    public void setVelocity(PhysicsVector linear, PhysicsVector angular) {
        world.setVelocity(this, linear, angular);
    }

    public void applyImpulse(PhysicsVector impulse, PhysicsVector worldPoint) {
        world.impulse(this, impulse, worldPoint);
    }

    public void sleep() {
        world.sleep(this);
    }

    public void wake() {
        world.wake(this);
    }

    public boolean isSimulationPaused() {
        world.requireBody(this);
        return simulationPaused;
    }

    public void setSimulationPaused(boolean paused) {
        world.setSimulationPaused(this, paused);
    }

    @Override
    public void close() {
        world.remove(this);
    }
}
