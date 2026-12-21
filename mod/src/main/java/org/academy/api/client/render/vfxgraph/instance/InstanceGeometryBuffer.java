package org.academy.api.client.render.vfxgraph.instance;

import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;

public final class InstanceGeometryBuffer {
    private @Nullable ByteBuffer vertices;
    private int vertexCount;
    private @Nullable ByteBuffer instances;
    private int instanceCount;
    private Vec3 origin = Vec3.ZERO;

    public void setFrame(@Nullable InstanceGeometryFrame frame) {
        if (frame == null) {
            vertices = null;
            vertexCount = 0;
            instances = null;
            instanceCount = 0;
            origin = Vec3.ZERO;
            return;
        }
        vertices = frame.vertices();
        vertexCount = frame.vertexCount();
        instances = frame.instances();
        instanceCount = frame.instanceCount();
        origin = frame.origin();
    }

    public Vec3 origin() {
        return origin;
    }

    public @Nullable ByteBuffer vertices() {
        return vertices;
    }

    public int vertexCount() {
        return vertexCount;
    }

    public @Nullable ByteBuffer instances() {
        return instances;
    }

    public int instanceCount() {
        return instanceCount;
    }

    public boolean isEmpty() {
        return vertexCount == 0 || instanceCount == 0;
    }
}
