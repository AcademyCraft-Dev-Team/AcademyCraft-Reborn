package org.academy.nativebridge.physics;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public final class NativePhysicsLibrary implements AutoCloseable {
    public static final int MAX_WORLDS = 8;
    private final Thread owner = Thread.currentThread();
    private final PhysicsNativeAccess access;
    private final Runnable release;
    private final Set<NativePhysicsWorld> worlds = new LinkedHashSet<>();
    private boolean closing;
    private boolean closed;

    NativePhysicsLibrary(PhysicsNativeAccess access, Runnable release) {
        this.access = Objects.requireNonNull(access, "access");
        this.release = Objects.requireNonNull(release, "release");
    }

    public static NativePhysicsLibrary openConfigured() throws IOException {
        return open(NativePhysicsArtifact.configured());
    }

    public static NativePhysicsLibrary openConfigured(Path conventionalDirectory) throws IOException {
        return open(NativePhysicsArtifact.configured(conventionalDirectory));
    }

    public static NativePhysicsLibrary open(NativePhysicsArtifact artifact) throws IOException {
        return new NativePhysicsLibrary(JniPhysicsAccess.open(artifact), () -> {});
    }

    public String bindingModuleName() {
        requireOpen();
        var module = access.getClass().getModule();
        return module.isNamed() ? module.getName() : "ALL-UNNAMED";
    }

    public boolean bindingNativeAccessEnabled() {
        requireOpen();
        try {
            return (boolean) Module.class.getMethod("isNativeAccessEnabled").invoke(access.getClass().getModule());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot query native access for " + bindingModuleName(), e);
        }
    }

    public NativePhysicsWorld createWorld(PhysicsVector worldOrigin, PhysicsVector gravity) {
        return createWorld(worldOrigin, gravity, false);
    }

    public NativePhysicsWorld createOnDemandWorld(PhysicsVector worldOrigin, PhysicsVector gravity) {
        return createWorld(worldOrigin, gravity, true);
    }

    private NativePhysicsWorld createWorld(PhysicsVector worldOrigin, PhysicsVector gravity, boolean onDemand) {
        requireOpen();
        Objects.requireNonNull(worldOrigin, "worldOrigin");
        Objects.requireNonNull(gravity, "gravity");
        PhysicsLimits.vector(gravity, 1.0E4, "gravity");
        var world = new NativePhysicsWorld(this, access, gravity, worldOrigin, onDemand);
        worlds.add(world);
        return world;
    }

    void requireWorldSlot() {
        if (worlds.stream().filter(NativePhysicsWorld::isAllocated).count() >= MAX_WORLDS) {
            throw new NativePhysicsException("world_create", 3);
        }
    }

    void requireOpen() {
        requireThread();
        if (closed || closing) throw new IllegalStateException("Native physics library is closing or closed");
    }

    void requireThread() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Native physics is confined to its creating thread");
    }

    void removed(NativePhysicsWorld world) {
        worlds.remove(world);
    }

    @Override
    public void close() {
        requireThread();
        if (closed) return;
        closing = true;
        Throwable failure = null;
        var reverse = new ArrayList<>(worlds).reversed();
        for (var world : reverse) {
            try {
                world.close();
            } catch (RuntimeException | AssertionError | LinkageError error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        if (worlds.isEmpty()) {
            try {
                access.close();
                release.run();
                closed = true;
            } catch (RuntimeException | AssertionError | LinkageError error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException error) throw error;
    }
}
